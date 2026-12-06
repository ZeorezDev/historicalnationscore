"""Install and inspect the official GeoNames snapshot beside its import manifest."""
import argparse
import collections
import datetime
import hashlib
import json
import os
from pathlib import Path
import shutil
import tempfile
import urllib.request
import zipfile

URL = "https://download.geonames.org/export/dump/cities500.zip"
parser = argparse.ArgumentParser()
parser.add_argument("directory", type=Path, help="Server config/geography or development data directory")
parser.add_argument("--archive", type=Path, help="Use an existing cities500.zip offline")
args = parser.parse_args()
args.directory.mkdir(parents=True, exist_ok=True)
counts = collections.Counter()
with tempfile.NamedTemporaryFile(dir=args.directory, suffix=".zip", delete=False) as stage:
    temp = Path(stage.name)
try:
    with (args.archive.open("rb") if args.archive else urllib.request.urlopen(URL, timeout=90)) as source, temp.open("wb") as target:
        modified = getattr(source, "headers", {}).get("Last-Modified")
        shutil.copyfileobj(source, target)
    digest = hashlib.sha256(temp.read_bytes()).hexdigest()
    seen = set()
    with zipfile.ZipFile(temp) as archive, archive.open("cities500.txt") as records:
        for raw in records:
            fields = raw.decode("utf-8").rstrip("\r\n").split("\t")
            if len(fields) != 19 or int(fields[0]) in seen:
                raise ValueError("Malformed or duplicate GeoNames record")
            seen.add(int(fields[0]))
            if not (-90 <= float(fields[4]) <= 90 and -180 <= float(fields[5]) <= 180):
                raise ValueError("Invalid latitude or longitude")
            reason = fields[7] if fields[6] != "P" or fields[7] in {"PPLH", "PPLQ", "PPLW", "PPLX"} else "eligible"
            counts[reason] += 1
    if not seen:
        raise ValueError("Empty dataset")
    os.replace(temp, args.directory / "cities500.zip")
    manifest = dict(provider="GeoNames", license="CC BY 4.0", source=URL, sha256=digest,
                    prepared_utc=datetime.datetime.now(datetime.timezone.utc).isoformat(),
                    last_modified=modified, total=len(seen), counts=dict(counts))
    report = json.dumps(manifest, ensure_ascii=False, indent=2)
    (args.directory / "dataset-manifest.json").write_text(report, encoding="utf-8")
    print(report)
finally:
    temp.unlink(missing_ok=True)
