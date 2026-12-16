#!/usr/bin/env python3
"""Builds Kist's offline place index (core/data/src/main/assets/geo/places.kpl) from GeoNames cities.

Source: the `cities.json` npm package (GeoNames cities with population > 1000, CC BY 4.0), e.g.
    npm pack cities.json@1.1.67 && tar xzf cities.json-1.1.67.tgz
    python3 -I tools/geo/build_offline_places.py package/cities.json core/data/src/main/assets/geo/places.kpl

Named .kpl, not .gz: AGP silently gunzips and renames *.gz assets. Format (big-endian, gzip-compressed), read by io.github.tebben.kist.core.engine.OfflinePlaceIndex:
    magic "KPL1", int32 count, u8 countryCount, countryCount x 2 ASCII bytes,
    then count rows sorted by latitude: int32 lat*1e5, int32 lon*1e5, u8 countryIndex, u8 nameLength, UTF-8 name.
"""
import gzip
import json
import struct
import sys


def main(src: str, dst: str) -> None:
    with open(src, encoding="utf-8") as fh:
        cities = json.load(fh)
    rows = []
    for c in cities:
        name = c["name"].strip()
        encoded = name.encode("utf-8")
        if not encoded or len(encoded) > 255 or len(c["country"]) != 2:
            continue
        rows.append((round(float(c["lat"]) * 1e5), round(float(c["lng"]) * 1e5), c["country"], encoded))
    rows.sort(key=lambda r: (r[0], r[1]))
    countries = sorted({r[2] for r in rows})
    index = {cc: i for i, cc in enumerate(countries)}
    assert len(countries) < 256
    out = bytearray(b"KPL1")
    out += struct.pack(">iB", len(rows), len(countries))
    for cc in countries:
        out += cc.encode("ascii")
    for lat, lon, cc, name in rows:
        out += struct.pack(">iiBB", lat, lon, index[cc], len(name))
        out += name
    with gzip.GzipFile(dst, "wb", compresslevel=9, mtime=0) as fh:
        fh.write(bytes(out))
    print(f"{len(rows)} places, {len(countries)} countries, {len(out)} bytes raw")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
