#!/usr/bin/env python3
"""Assemble the four published, checksum-pinned Oman layer packages into one country download."""
import argparse, hashlib, json, shutil, urllib.request, zipfile
from pathlib import Path
from urllib.parse import urlparse

LAYERS=("road","satellite","hybrid","terrain")
LIMIT=8*1024*1024*1024

def sha(path):
    h=hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda:f.read(1024*1024),b""): h.update(block)
    return h.hexdigest()

def validate_hybrid_provenance(package_manifests):
    """Reject a country bundle whose Hybrid layer was built from older source packages."""
    hybrid=package_manifests.get("hybrid",{})
    quality=hybrid.get("dataQuality")
    if not isinstance(quality,dict):
        raise ValueError("Hybrid package is missing source provenance metadata")
    expected={"roadPackageId":package_manifests.get("road",{}).get("packageId"),
              "satellitePackageId":package_manifests.get("satellite",{}).get("packageId")}
    for field,package_id in expected.items():
        if not package_id or quality.get(field)!=package_id:
            raise ValueError("Hybrid package is stale: "+field+" does not match the published source package")

def download(url,dest):
    u=urlparse(url)
    if u.scheme!="https" or u.hostname not in ("github.com","objects.githubusercontent.com","release-assets.githubusercontent.com") or u.username or u.password:
        raise ValueError("Refusing untrusted package URL: "+url)
    req=urllib.request.Request(url,headers={"User-Agent":"OfflineRoadTracker-CountryBundle/1.0"})
    total=0
    with urllib.request.urlopen(req,timeout=240) as response,dest.open("wb") as out:
        while True:
            chunk=response.read(1024*1024)
            if not chunk: break
            total+=len(chunk)
            if total>2*1024*1024*1024: raise ValueError("A layer package exceeds 2 GiB")
            out.write(chunk)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--catalog",type=Path,required=True)
    p.add_argument("--packages-dir",type=Path,required=True)
    p.add_argument("--output",type=Path,required=True)
    p.add_argument("--metadata",type=Path,required=True)
    a=p.parse_args()
    catalog=json.loads(a.catalog.read_text(encoding="utf-8"))
    if catalog.get("schemaVersion")!=1 or catalog.get("region")!="OM": raise ValueError("Unsupported Oman catalog")
    entries={x.get("layerType"):x for x in catalog.get("packages",[])}
    if set(entries)!=set(LAYERS): raise ValueError("Catalog must publish exactly Road, Satellite, Hybrid and Terrain")
    a.packages_dir.mkdir(parents=True,exist_ok=True)
    manifest_packages=[]; files={}; package_manifests={}; downloaded=set()
    for layer in LAYERS:
        item=entries[layer]
        package_id=item.get("packageId")
        version=item.get("version")
        url=item.get("url")
        expected=item.get("sha256","").lower()
        if not package_id or not version or len(expected)!=64: raise ValueError("Incomplete catalog record: "+layer)
        path=a.packages_dir/(layer+".zip")
        if not path.is_file(): download(url,path); downloaded.add(path)
        actual=sha(path)
        if actual!=expected: raise ValueError("Published "+layer+" checksum does not match catalog")
        with zipfile.ZipFile(path) as z:
            for info in z.infolist():
                if info.is_dir(): continue
                with z.open(info) as stream:
                    while stream.read(1024*1024): pass  # CRC, streamed
            if len(z.namelist())!=len(set(z.namelist())): raise ValueError("Duplicate entries in "+layer+" package")
            m=json.loads(z.read("manifest.json"))
            package_manifests[layer]=m
            if m.get("region")!="OM" or m.get("layerType")!=layer or m.get("packageId")!=package_id or str(m.get("version"))!=str(version):
                raise ValueError("Package manifest does not match catalog: "+layer)
        name="packages/"+layer+".zip"
        files[name]=path
        manifest_packages.append({"layerType":layer,"packageId":package_id,"version":version,
            "file":name,"sha256":actual,"sizeBytes":path.stat().st_size,"dataUpdatedAt":item.get("dataUpdatedAt",version)})
    validate_hybrid_provenance(package_manifests)
    manifest={"schemaVersion":1,"bundleId":"oman-complete-offline-map","region":"OM",
        "version":"+".join(str(entries[x]["version"]) for x in LAYERS),
        "generatedAt":catalog.get("generatedAt",""),"packages":manifest_packages}
    a.output.parent.mkdir(parents=True,exist_ok=True)
    tmp=a.output.with_suffix(a.output.suffix+".tmp"); tmp.unlink(missing_ok=True)
    payload_bytes=sum(path.stat().st_size for path in files.values())
    reclaimable=sum(path.stat().st_size for path in downloaded)
    free=shutil.disk_usage(a.output.parent).free
    print(f"Disk free before country ZIP: {free} bytes; payload {payload_bytes}; reclaimable downloads {reclaimable}",flush=True)
    if free+reclaimable < payload_bytes+16*1024*1024:
        raise OSError("Not enough disk space for country bundle ZIP packaging")
    try:
        with zipfile.ZipFile(tmp,"w",compression=zipfile.ZIP_STORED,allowZip64=True) as z:
            z.writestr("manifest.json",json.dumps(manifest,ensure_ascii=False,indent=2)+"\n")
            for name,path in files.items():
                z.write(path,name)  # streamed, not read into RAM
                if path in downloaded:
                    # Staging download already copied; freeing it now
                    # keeps four layer ZIPs + bundle from peaking together.
                    # A rerun re-downloads any missing layer.
                    path.unlink(missing_ok=True)
        with zipfile.ZipFile(tmp) as z:
            saved=json.loads(z.read("manifest.json"))
            if saved!=manifest: raise ValueError("Country bundle manifest changed")
            for item in saved["packages"]:
                digest=hashlib.sha256()
                with z.open(item["file"]) as stream:
                    for chunk in iter(lambda:stream.read(1024*1024),b""): digest.update(chunk)
                if digest.hexdigest()!=item["sha256"]: raise ValueError("Nested package hash mismatch")
            if set(z.namelist())!={"manifest.json"}|{x["file"] for x in manifest_packages}:
                raise ValueError("Unexpected country bundle contents")
        tmp.replace(a.output)
    finally: tmp.unlink(missing_ok=True)
    metadata={"region":"OM","bundleId":manifest["bundleId"],"version":manifest["version"],
        "url":"https://github.com/samshua284-gif/Offline-Road-Tracker/releases/download/oman-offline-data/oman-country-bundle.zip",
        "sha256":sha(a.output),"sizeBytes":a.output.stat().st_size,"packages":manifest_packages}
    a.metadata.write_text(json.dumps(metadata,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    print(json.dumps(metadata,ensure_ascii=False,indent=2))
if __name__=="__main__": main()
