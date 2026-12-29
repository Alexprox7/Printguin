"""Prova del driver Brother senza stampante: pagina -> driver -> brdecode -> stessa pagina.

Uso: python3 roundtrip.py <rastertobrlaser> <brdecode>     (solo libreria standard)
"""
import random, struct, subprocess, sys, tempfile, unittest
from pathlib import Path

DRIVER = BRDECODE = None
W, H = 4825, 6816                      # A4 a 600 dpi meno i margini 8/8/8/16 pt
STRIDE = (W + 7) // 8


def header(width=W, height=H, stride=None, copies=1, duplex=0, tumble=0, eco=0, density=100, size="A4", bpp=1):
    h = bytearray(1796)                # cups_page_header2_t
    u32 = lambda off, *v: struct.pack_into(f"<{len(v)}I", h, off, *v)
    text = lambda off, s: struct.pack_into("64s", h, off, s.encode())
    text(128, "PLAIN")                 # MediaType
    u32(272, duplex); u32(276, 600, 600); u32(340, copies); u32(368, tumble)
    u32(372, width, height)
    u32(384, 1, bpp, STRIDE if stride is None else stride, 0, 3)  # bit, bit/pixel, byte/riga, ordine, nero=1
    u32(420, 1)                        # cupsNumColors
    u32(452 + 40, eco, density)        # cupsInteger[10], [11]
    text(1732, size)                   # cupsPageSizeName
    return bytes(h)


def raster(*pages):
    return b"3SaR" + b"".join(h + data for h, data in pages)


def text_like(seed, height=H):
    """Righe con tratti neri ripetuti, spazi bianchi e un po' di rumore, come testo e foto."""
    r, rows, row = random.Random(seed), [], bytes(STRIDE)
    for y in range(height):
        if y % 200 < 60:
            row = bytes(STRIDE)
        elif y % 7 == 0:
            b = bytearray(STRIDE)
            for _ in range(40):
                x, n = r.randrange(STRIDE - 12), r.randrange(1, 12)
                b[x:x + n] = b"\xff" * n
            row = bytes(b)
        if 3000 < y < 3300:
            row = r.randbytes(STRIDE)  # il caso peggiore per la compressione
        rows.append(row)
    return b"".join(rows)


def run(data):
    return subprocess.run([DRIVER, "1", "", "prova", "1", ""], input=data, capture_output=True, timeout=60)


def decode(prn):
    with tempfile.TemporaryDirectory() as d:
        (Path(d) / "x.prn").write_bytes(prn)
        subprocess.run([BRDECODE, "x.prn", "p"], cwd=d, check=True, capture_output=True, timeout=60)
        out = []
        for n in range(1, len(list(Path(d).glob("p-*.pbm"))) + 1):
            head, body = (Path(d) / f"p-{n}.pbm").read_bytes().split(b"\n", 1)
            _, w, h = head.split(); w = int(w) // 8
            out.append(b"".join(body[i * w:(i + 1) * w].ljust(STRIDE, b"\0") for i in range(int(h))))
        return out


class Driver(unittest.TestCase):
    def test_pages_come_back_identical(self):
        pages = [text_like(1), bytes(STRIDE * H), b"\xff" * (STRIDE * H), text_like(2)]
        p = run(raster(*[(header(), d) for d in pages]))
        self.assertEqual(p.returncode, 0, p.stderr)
        got = decode(p.stdout)
        self.assertEqual(len(got), 4)
        for i, (a, b) in enumerate(zip(pages, got)):
            self.assertTrue(a == b, f"pagina {i + 1} diversa")

    def test_printer_settings(self):
        blank = bytes(STRIDE * 8)
        p = run(raster((header(height=8), blank))).stdout
        for s in (b"RESOLUTION = 600\n", b"ECONOMODE = OFF\n", b"DENSITY=0\n", b"PAPER = A4\n", b"MEDIATYPE = PLAIN\n",
                  b"\x1b&l1X", b"\x1b&l0S"):
            self.assertIn(s, p)
        p = run(raster((header(height=8, copies=3, duplex=1, eco=1, density=103, size="Legal"), blank))).stdout
        for s in (b"ECONOMODE = ON\n", b"DENSITY=3\n", b"PAPER = LEGAL\n", b"\x1b&l3X", b"\x1b&l2S"):
            self.assertIn(s, p)

    def test_damaged_input_is_an_error(self):
        """Un lavoro interrotto non deve sembrare riuscito: uscirebbe una pagina a meta'."""
        page = text_like(3, 200)
        good = raster((header(height=200), page))
        for name, data in {
            "vuoto": b"", "sigla errata": b"XXXX" + good[4:], "sola sigla": good[:4],
            "intestazione tronca": good[:900], "pixel tronchi": good[:-1],
            "seconda intestazione tronca": good + header()[:10],
            "riga di zero byte": raster((header(height=200, stride=0), b"")),
            "riga piu' corta della larghezza": raster((header(height=200, stride=STRIDE - 1), page)),
            "altezza zero": raster((header(height=0), b"")),
            "altezza enorme": raster((header(height=2**32 - 1), page)),
            "colore": raster((header(height=200, bpp=24, stride=W * 3), page)),
        }.items():
            with self.subTest(name):
                p = run(data)
                self.assertGreater(p.returncode, 0, p.stderr)  # >0: errore dichiarato, non crash
                self.assertIn(b"ERROR", p.stderr)


if __name__ == "__main__":
    DRIVER, BRDECODE = (str(Path(a).resolve()) for a in sys.argv[1:3])
    unittest.main(argv=sys.argv[:1], verbosity=2)
