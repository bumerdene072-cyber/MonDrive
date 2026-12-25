"""APK доторх manifest-ийн placeholder шинжийг foregroundServiceType болгоно.
API 23-ын aapt энэ шинжийг мэддэггүй. Систем шинжийг нэрээр нь биш, дугаараар нь таньдаг."""
import os, struct, sys, zipfile

OLD, NEW = 0x01010446, 0x01010599  # maxRecents -> foregroundServiceType
apk = sys.argv[1]
tmp = apk + ".tmp"
with zipfile.ZipFile(apk) as zin, zipfile.ZipFile(tmp, "w") as zout:
    for i in zin.infolist():
        d = zin.read(i)
        if i.filename == "AndroidManifest.xml":
            pos, done = 8, 0
            while pos < len(d):
                kind, head, size = struct.unpack_from("<HHI", d, pos)
                if kind == 0x0180:  # RES_XML_RESOURCE_MAP
                    ids = list(struct.unpack_from("<%dI" % ((size - head) // 4), d, pos + head))
                    done = ids.count(OLD)
                    ids = [NEW if x == OLD else x for x in ids]
                    d = d[:pos + head] + struct.pack("<%dI" % len(ids), *ids) + d[pos + size:]
                pos += size
            if done != 1:
                sys.exit("manifest patch: placeholder not found")
        zout.writestr(i, d)
os.replace(tmp, apk)
