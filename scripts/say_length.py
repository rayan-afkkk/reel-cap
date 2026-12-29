"""Writes a length into the head of an MP4 that was saved in pieces, as some recorders and downloads do.

Usage: say_length.py <file.mp4> <seconds>

Only for test videos: everything that asks "how long is it?" gets an answer, while there is still no list of where the
pieces are, so nothing can jump in it.
"""
import struct
import sys

path, seconds = sys.argv[1], float(sys.argv[2])
data = bytearray(open(path, "rb").read())


def boxes(start, end):
    while start + 8 <= end:
        size, kind = struct.unpack_from(">I4s", data, start)
        if size < 8:
            return
        yield kind, start + 8, start + size
        start += size


def visit(start, end, movie_scale):
    for kind, body, stop in boxes(start, end):
        long = data[body] == 1
        if kind in (b"mvhd", b"mdhd"):
            at = body + (20 if long else 12)
            scale = struct.unpack_from(">I", data, at)[0]
            if kind == b"mvhd":
                movie_scale = scale
            struct.pack_into(">Q" if long else ">I", data, at + 4, round(seconds * scale))
        elif kind == b"tkhd":
            struct.pack_into(">Q" if long else ">I", data, body + (28 if long else 20), round(seconds * movie_scale))
        elif kind in (b"moov", b"trak", b"mdia"):
            movie_scale = visit(body, stop, movie_scale)
    return movie_scale


visit(0, len(data), 1000)
open(path, "wb").write(data)
