#!/usr/bin/env python3
"""Build a Hybrid package by combining the verified Oman Road and Satellite packages."""
import argparse, datetime as dt, hashlib, json, shutil, urllib.request, zipfile
from pathlib import Path
from urllib.parse import urlparse

BASE="https://github.com/samshua284-gif/Offline-Road-Tracker/releases/download/oman-offline-data/"
LIMIT=2*1024*1024*1024

def sha(data): return hashlib.sha256(data).hexdigest()

def pmtiles(data, role, total_size=None):
    if len(data)<127 or data[:7]!=b"PMTiles" or data[7]!=3: raise ValueError("Source is not PMTiles v3")
    u=lambda n:int.from_bytes(data[n:n+8],"little")
    a,b,c,d,e,f,g,h=u(8),u(16),u(24),u(32),u(40),u(48),u(56),u(64)
    size=total_size if total_size is not None else len(data)
    if not (a>=127 and a<=size and 0<b<=size-a and c>=a+b and c<=size and 0<d<=size-c and e>=c+d and e<=size and 0<=f<=size-e and g>=e+f and g<=size and 0<=h<=size-g and u(72)>0):
        raise ValueError("PMTiles header sections are invalid")
    if role=="vector" and data[99]!=1: raise ValueError("Road archive is not MVT")
    if role=="raster" and data[99] not in (2,3,4,5): raise ValueError("Satellite archive is not raster")
    if data[100]>data[101] or data[101]>22: raise ValueError("Invalid PMTiles zoom range")

def _stream_sha(stream):
    h=hashlib.sha256(); head=b""; size=0
    while True:
        chunk=stream.read(1024*1024)
        if not chunk: break
        if len(head)<130: head+=chunk[:130-len(head)]
        size+=len(chunk); h.update(chunk)
    return h.hexdigest(),size,head

def read_package(path, layer):
    """Validate by streaming; never hold a whole source package in RAM."""
    if path.stat().st_size>LIMIT: raise ValueError("Source package exceeds size limit")
    inventory={}
    with zipfile.ZipFile(path) as z:
        names=z.namelist()
        if len(names)!=len(set(names)): raise ValueError("Duplicate source package paths")
        for info in z.infolist():
            if info.is_dir(): continue
            # Reading to EOF also verifies the entry CRC.
            with z.open(info) as stream:
                digest,size,head=_stream_sha(stream)
            if size!=info.file_size: raise ValueError("Source package entry size mismatch: "+info.filename)
            inventory[info.filename]={"sha256":digest,"size":size,"head":head}
        manifest_info=inventory.get("manifest.json")
        if manifest_info is None or manifest_info["size"]>16*1024*1024:
            raise ValueError("Source package manifest missing or too large")
        manifest=json.loads(z.read("manifest.json"))
    if manifest.get("packageSchemaVersion")!=1 or manifest.get("region")!="OM" or manifest.get("layerType")!=layer:
        raise ValueError("Source package manifest type/schema/region mismatch")
    assets=manifest.get("assets")
    if not isinstance(assets,list) or not assets: raise ValueError("Source package has no assets")
    expected="vector" if layer=="road" else "raster"
    for item in assets:
        name=item.get("file","")
        entry=inventory.get("assets/"+name)
        if not name or ".." in Path(name).parts or entry is None or entry["sha256"]!=item.get("sha256") or item.get("role")!=expected:
            raise ValueError("Source asset missing, unsafe, wrong role, or hash mismatch: "+str(name))
        pmtiles(entry["head"],expected,entry["size"])
    if layer=="road":
        glyphs=manifest.get("glyphs")
        if not isinstance(glyphs,dict) or not glyphs.get("files"): raise ValueError("Road glyph inventory missing")
        for item in glyphs["files"]:
            entry=inventory.get(item.get("file",""))
            if entry is None or entry["sha256"]!=item.get("sha256"): raise ValueError("Road glyph checksum mismatch")
    return manifest,inventory

def sources_merge(a,b):
    out={}; satellite_ids={}
    for item in a:
        sid=item.get("id")
        if not sid or not all(str(item.get(k) or "").strip() for k in ("name","url","release","license","attribution")):
            raise ValueError("Incomplete source attribution")
        u=urlparse(item["url"])
        if u.scheme!="https" or not u.hostname or u.username or u.password: raise ValueError("Unsafe source URL")
        if sid in out: raise ValueError("Duplicate Road source ID: "+sid)
        out[sid]=dict(item)
    for item in b:
        sid=item.get("id")
        if not sid or not all(str(item.get(k) or "").strip() for k in ("name","url","release","license","attribution")):
            raise ValueError("Incomplete source attribution")
        u=urlparse(item["url"])
        if u.scheme!="https" or not u.hostname or u.username or u.password: raise ValueError("Unsafe source URL")
        old=out.get(sid)
        if old is None:
            out[sid]=dict(item); satellite_ids[sid]=sid; continue
        if all(old.get(k)==item.get(k) for k in ("url","license","licenseUrl","attribution")):
            old["release"]=" | ".join(sorted({str(old["release"]),str(item["release"])}))
            satellite_ids[sid]=sid
        else:
            new_id="satellite-"+sid
            suffix=2
            while new_id in out:
                new_id="satellite-"+sid+"-"+str(suffix); suffix+=1
            copy=dict(item); copy["id"]=new_id; out[new_id]=copy; satellite_ids[sid]=new_id
    return list(out.values()),satellite_ids

def parse_update(value):
    text=str(value or "").strip()
    try:
        return dt.datetime.fromisoformat(text.replace("Z","+00:00")).replace(tzinfo=dt.timezone.utc) if "T" not in text else dt.datetime.fromisoformat(text.replace("Z","+00:00"))
    except ValueError:
        try: return dt.datetime.strptime(text,"%Y.%m.%d").replace(tzinfo=dt.timezone.utc)
        except ValueError: raise ValueError("Unsupported source data update timestamp: "+text)

def hybrid_version(road_version,sat_version):
    # Carry the road pack revision (4th dotted part) so a hybrid rebuilt with
    # the landmarks road pack outranks the previous hybrid of the same date.
    base=max(str(road_version),str(sat_version))
    # Carry the highest revision (4th dotted part) from either source pack
    # (road landmarks revision, satellite highlight-rolloff revision) so a
    # rebuilt hybrid always outranks the previous hybrid of the same date.
    revisions=[int(v.split(".")[3]) for v in (str(road_version),str(sat_version))
               if len(v.split("."))>3 and v.split(".")[3].isdigit()]
    if revisions:
        return ".".join(base.split(".")[:3])+"."+str(max(revisions))
    return base

def build(road_path,sat_path,out_path,consume_sources=False):
    road,rf=read_package(road_path,"road")
    sat,sf=read_package(sat_path,"satellite")
    sources,satellite_source_ids=sources_merge(road.get("sources",[]),sat.get("sources",[]))
    ids={x["id"] for x in sources}; assets=[]; payload={}
    for manifest,files,role,source_path in ((road,rf,"vector",road_path),(sat,sf,"raster",sat_path)):
        for original in manifest["assets"]:
            item=dict(original); item["role"]=role
            if role=="raster": item["sourceId"]=satellite_source_ids[item["sourceId"]]
            if item.get("sourceId") not in ids: raise ValueError("Asset references unknown source")
            name=item["file"]; dest="assets/"+name
            if dest in payload: raise ValueError("Asset filename collision")
            payload[dest]=(source_path,dest,files[dest]["size"]); assets.append(item)
    if sum(x["role"]=="vector" for x in assets)<1 or sum(x["role"]=="raster" for x in assets)!=1 or len(assets)>20:
        raise ValueError("Hybrid requires one raster and one or more vector assets (maximum twenty total)")
    glyphs=road["glyphs"]
    for item in glyphs["files"]:
        name=item["file"]
        if name in payload or name not in rf: raise ValueError("Missing/duplicate glyph")
        payload[name]=(road_path,name,rf[name]["size"])
    manifest={"packageSchemaVersion":1,"packageId":"oman-hybrid-sentinel2-osm",
      "version":hybrid_version(road["version"],sat["version"]),
      "dataUpdatedAt":max(
          [(str(road.get("dataUpdatedAt") or road["version"]),parse_update(road.get("dataUpdatedAt") or road["version"])),
           (str(sat.get("dataUpdatedAt") or sat["version"]),parse_update(sat.get("dataUpdatedAt") or sat["version"]))],
          key=lambda item:item[1])[0],
      "region":"OM","layerType":"hybrid","sources":sources,"assets":assets,"glyphs":glyphs,
      "dataQuality":{"composition":"Sentinel-2 true-colour raster beneath HOT/OSM vector roads, places, buildings and landmarks",
       "roadPackageId":road.get("packageId"),"satellitePackageId":sat.get("packageId"),
       "roadDataQuality":road.get("dataQuality",{}),"satelliteDataQuality":sat.get("dataQuality",{}),
       "coverageNote":"Hybrid coverage is limited by source package coverage; satellite transparency and verified road labels are preserved."}}
    out_path.parent.mkdir(parents=True,exist_ok=True); tmp=out_path.with_suffix(out_path.suffix+".tmp")
    tmp.unlink(missing_ok=True)  # stale duplicate from a failed run
    payload_bytes=sum(size for _src,_name,size in payload.values())
    reclaimable=sum(Path(x).stat().st_size for x in (road_path,sat_path)) if consume_sources else 0
    free=shutil.disk_usage(out_path.parent).free
    print(f"Disk free before hybrid ZIP: {free} bytes; payload {payload_bytes}; reclaimable sources {reclaimable}",flush=True)
    if free+reclaimable < payload_bytes+16*1024*1024:
        raise OSError("Not enough disk space for hybrid ZIP packaging")
    try:
        with zipfile.ZipFile(tmp,"w",compression=zipfile.ZIP_STORED,allowZip64=True) as z:
            z.writestr("manifest.json",json.dumps(manifest,ensure_ascii=False,indent=2)+"\n")
            # Stream entry-to-entry grouped by source.  Downloaded
            # sources are deleted as soon as their entries are copied,
            # so source ZIPs + hybrid ZIP do not all peak together.
            for source_path in (road_path,sat_path):
                entries=[(dest,name) for dest,(src,name,_size) in payload.items() if src==source_path]
                if entries:
                    with zipfile.ZipFile(source_path) as zin:
                        for dest,name in entries:
                            info=zipfile.ZipInfo(dest,date_time=(1980,1,1,0,0,0))
                            info.compress_type=zipfile.ZIP_STORED
                            info.external_attr=0o600<<16
                            with zin.open(name) as src,z.open(info,"w",force_zip64=True) as dst:
                                shutil.copyfileobj(src,dst,1024*1024)
                if consume_sources:
                    Path(source_path).unlink(missing_ok=True)
        with zipfile.ZipFile(tmp) as z:
            stored=json.loads(z.read("manifest.json"))
            if stored!=manifest: raise ValueError("Hybrid manifest verification failed")
            for item in assets:
                with z.open("assets/"+item["file"]) as stream:
                    digest,_size,_head=_stream_sha(stream)
                if digest!=item["sha256"]: raise ValueError("Hybrid asset hash mismatch")
            for item in glyphs["files"]:
                with z.open(item["file"]) as stream:
                    digest,_size,_head=_stream_sha(stream)
                if digest!=item["sha256"]: raise ValueError("Hybrid glyph hash mismatch")
            expected={"manifest.json"}|{"assets/"+x["file"] for x in assets}|{x["file"] for x in glyphs["files"]}
            if set(z.namelist())!=expected: raise ValueError("Hybrid package inventory mismatch")
        tmp.replace(out_path)
    finally: tmp.unlink(missing_ok=True)
    with out_path.open("rb") as stream: package_sha,_size,_head=_stream_sha(stream)
    return {"package":str(out_path),"packageBytes":out_path.stat().st_size,"sha256":package_sha,
      "assets":[{"file":x["file"],"role":x["role"]} for x in assets],"glyphCount":len(glyphs["files"])}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--road-package",type=Path); p.add_argument("--satellite-package",type=Path)
    p.add_argument("--download-dir",type=Path); p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    if a.download_dir:
        a.download_dir.mkdir(parents=True,exist_ok=True)
        paths=[]
        for name in ("oman-road-package.zip","oman-satellite-package.zip"):
            url=BASE+name; u=urlparse(url)
            if u.scheme!="https" or u.hostname!="github.com": raise ValueError("Untrusted release URL")
            dest=a.download_dir/name
            req=urllib.request.Request(url,headers={"User-Agent":"OfflineRoadTracker-HybridBuilder/1.0"})
            with urllib.request.urlopen(req,timeout=180) as r,dest.open("wb") as f:
                total=0
                while True:
                    chunk=r.read(1024*1024)
                    if not chunk: break
                    total+=len(chunk)
                    if total>LIMIT: raise ValueError("Downloaded source package too large")
                    f.write(chunk)
            paths.append(dest)
        road,sat=paths
    else:
        if not a.road_package or not a.satellite_package: p.error("provide --download-dir or both source package paths")
        road,sat=a.road_package,a.satellite_package
    print(json.dumps(build(road,sat,a.output,consume_sources=bool(a.download_dir)),ensure_ascii=False,indent=2))
if __name__=="__main__": main()
