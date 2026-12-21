#!/usr/bin/env python3
"""Edits compiled Android XML (AndroidManifest.xml, res/xml/*.xml) and resources.arsc in place.

  apkfix.py rename OLD NEW FILE...   replace a package name inside the files' string pools
                                     (OLD and NEW must have the same length, so the pools keep
                                     their layout)
  apkfix.py label MANIFEST TEXT      give <application> and the launcher activities the label TEXT
"""
import struct
import sys

RES_STRING_POOL = 0x0001
RES_XML_START_ELEMENT = 0x0102
RES_XML_END_ELEMENT = 0x0103
RES_XML_RESOURCE_MAP = 0x0180
ATTR_LABEL = 0x01010001
ATTR_NAME = 0x01010003
TYPE_STRING = 0x03
UTF8_FLAG = 0x100


def rename(old, new, paths):
    if len(old) != len(new):
        sys.exit("rename: %s and %s differ in length" % (old, new))
    total = 0
    for path in paths:
        data = open(path, "rb").read()
        count = 0
        for enc in ("utf-8", "utf-16-le"):
            o, n = old.encode(enc), new.encode(enc)
            count += data.count(o)
            data = data.replace(o, n)
        if count:
            open(path, "wb").write(data)
            print("  %s: %d" % (path, count))
            total += count
    print("renamed %d occurrences" % total)


class Pool:
    """The string pool of a compiled XML file (UTF-16 or UTF-8)."""

    def __init__(self, data, off):
        (self.type, self.header_size, self.size, self.count, self.style_count, self.flags,
         self.strings_start, self.styles_start) = struct.unpack_from("<HHIIIIII", data, off)
        self.off = off
        self.utf8 = bool(self.flags & UTF8_FLAG)
        if self.style_count:
            sys.exit("label: string pools with styles aren't supported")
        offsets = struct.unpack_from("<%dI" % self.count, data, off + self.header_size)
        base = off + self.strings_start
        self.strings = [self._read(data, base + o) for o in offsets]

    def _read(self, data, p):
        if self.utf8:
            n = data[p]
            p += 2 if n & 0x80 else 1
            blen = data[p]
            if blen & 0x80:
                blen = ((blen & 0x7F) << 8) | data[p + 1]
                p += 1
            p += 1
            return data[p:p + blen].decode("utf-8")
        (n,) = struct.unpack_from("<H", data, p)
        p += 2
        if n & 0x8000:
            (lo,) = struct.unpack_from("<H", data, p)
            n = ((n & 0x7FFF) << 16) | lo
            p += 2
        return data[p:p + 2 * n].decode("utf-16-le")

    def _encode(self, s):
        if self.utf8:
            b = s.encode("utf-8")
            if len(s) > 0x7F or len(b) > 0x7F:
                sys.exit("label: string too long")
            return bytes([len(s), len(b)]) + b + b"\0"
        if len(s) > 0x7FFF:
            sys.exit("label: string too long")
        return struct.pack("<H", len(s)) + s.encode("utf-16-le") + b"\0\0"

    def build(self):
        blobs, offsets, pos = [], [], 0
        for s in self.strings:
            e = self._encode(s)
            offsets.append(pos)
            blobs.append(e)
            pos += len(e)
        body = b"".join(blobs)
        body += b"\0" * (-len(body) % 4)
        strings_start = 28 + 4 * len(self.strings)
        size = strings_start + len(body)
        header = struct.pack("<HHIIIIII", RES_STRING_POOL, 28, size, len(self.strings), 0,
                             self.flags & ~1, strings_start, 0)
        return header + struct.pack("<%dI" % len(offsets), *offsets) + body


def label(path, text):
    data = bytearray(open(path, "rb").read())
    pool = Pool(data, 8)
    pool_end = 8 + pool.size
    resmap = []
    elements = []  # [name, {attr resid: (attr offset)}, parent index]
    stack = []
    p = pool_end
    while p < len(data):
        ctype, hsize, csize = struct.unpack_from("<HHI", data, p)
        if ctype == RES_XML_RESOURCE_MAP:
            resmap = list(struct.unpack_from("<%dI" % ((csize - hsize) // 4), data, p + hsize))
        elif ctype == RES_XML_START_ELEMENT:
            ext = p + hsize
            _ns, name, astart, asize, acount = struct.unpack_from("<iIHHH", data, ext)
            attrs = {}
            for i in range(acount):
                a = ext + astart + i * asize
                aname = struct.unpack_from("<I", data, a + 4)[0]
                if aname < len(resmap):
                    attrs[resmap[aname]] = a
            elements.append([pool.strings[name], attrs, stack[-1] if stack else None])
            stack.append(len(elements) - 1)
        elif ctype == RES_XML_END_ELEMENT:
            stack.pop()
        p += csize

    def string_value(a):
        dtype = data[a + 15]
        idx = struct.unpack_from("<I", data, a + 16)[0]
        return pool.strings[idx] if dtype == TYPE_STRING else None

    # Activities (and aliases) with a LAUNCHER category among their descendants.
    launchers = set()
    for i, (name, attrs, parent) in enumerate(elements):
        if name == "category" and ATTR_NAME in attrs \
                and string_value(attrs[ATTR_NAME]) == "android.intent.category.LAUNCHER":
            j = parent
            while j is not None and elements[j][0] not in ("activity", "activity-alias"):
                j = elements[j][2]
            if j is not None:
                launchers.add(j)

    pool.strings.append(text)
    idx = len(pool.strings) - 1
    changed = 0
    for i, (name, attrs, _parent) in enumerate(elements):
        if (name == "application" or i in launchers) and ATTR_LABEL in attrs:
            a = attrs[ATTR_LABEL]
            struct.pack_into("<I", data, a + 8, idx)          # raw value
            data[a + 15] = TYPE_STRING                         # typed value type
            struct.pack_into("<I", data, a + 16, idx)          # typed value data
            changed += 1
    new_pool = pool.build()
    out = data[:8] + new_pool + data[pool_end:]
    struct.pack_into("<I", out, 4, len(out))
    open(path, "wb").write(bytes(out))
    print("labelled %d elements %r" % (changed, text))


if __name__ == "__main__":
    if len(sys.argv) >= 5 and sys.argv[1] == "rename":
        rename(sys.argv[2], sys.argv[3], sys.argv[4:])
    elif len(sys.argv) == 4 and sys.argv[1] == "label":
        label(sys.argv[2], sys.argv[3])
    else:
        sys.exit(__doc__)
