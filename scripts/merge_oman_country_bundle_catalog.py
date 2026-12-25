#!/usr/bin/env python3
"""Add the verified all-layers country bundle descriptor to the Oman map catalog."""
import argparse,json,re
from pathlib import Path

def merge_catalog(catalog,metadata):
    if catalog.get("schemaVersion")!=1 or catalog.get("region")!="OM" or metadata.get("region")!="OM":
        raise ValueError("Country bundle metadata/catalog validation failed")
    if not re.fullmatch(r"[a-fA-F0-9]{64}",str(metadata.get("sha256",""))):
        raise ValueError("Invalid country bundle SHA-256")
    if {x.get("layerType") for x in metadata.get("packages",[])}!={"road","satellite","hybrid","terrain"}:
        raise ValueError("Country bundle does not contain all four map layers")
    result=dict(catalog)
    result["countryBundle"]={k:metadata[k] for k in ("region","bundleId","version","url","sha256","sizeBytes")}
    return result

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--catalog",type=Path,required=True)
    p.add_argument("--metadata",type=Path,required=True)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    catalog=json.loads(a.catalog.read_text(encoding="utf-8"))
    metadata=json.loads(a.metadata.read_text(encoding="utf-8"))
    a.output.write_text(json.dumps(merge_catalog(catalog,metadata),ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
if __name__=="__main__": main()
