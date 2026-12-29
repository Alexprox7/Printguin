"""Pagina di prova per la Brother: verifica driver, margini, retini e fronte/retro dal PC Windows.

  python tools/pagina_di_prova.py prova.prn                  crea il file per la stampante (serve WSL)
  python tools/pagina_di_prova.py prova.prn --stampa "NOME"  lo invia alla stampante Windows indicata

I righelli indicano i millimetri dal bordo vero del foglio: se su carta non coincidono, la differenza
e' la correzione da applicare nell'app.
"""
import argparse, ctypes, subprocess, sys
from ctypes import wintypes as w
from pathlib import Path
from PIL import Image, ImageChops, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "native" / "tests"))
import roundtrip as rt

DPI, PAGE = 600, (4960, 7016)                     # A4 intero
LEFT, TOP = round(8 / 72 * DPI), round(16 / 72 * DPI)
mm = lambda v: round(v / 25.4 * DPI)
font = lambda pt: ImageFont.truetype("arial.ttf", round(pt / 72 * DPI))


def page(title, notes):
    grey = Image.new("L", PAGE, 255); d = ImageDraw.Draw(grey)
    for i in range(0, 211):                        # righelli dal bordo sinistro e dal bordo alto
        n = 6 if i % 10 == 0 else 4 if i % 5 == 0 else 2
        d.line([(mm(i), mm(20)), (mm(i), mm(20 + n))], fill=0, width=4)
        d.line([(mm(15), mm(i + 30)), (mm(15 + n), mm(i + 30))], fill=0, width=4)
        if i % 10 == 0:
            d.text((mm(i), mm(27)), str(i), font=font(7), fill=0, anchor="ma")
            d.text((mm(22), mm(i + 30)), str(i + 30), font=font(7), fill=0, anchor="lm")
    d.text((mm(40), mm(45)), title, font=font(28), fill=0)
    for i, line in enumerate(notes):
        d.text((mm(40), mm(62 + i * 7)), line, font=font(12), fill=0)
    for i, pt in enumerate((6, 8, 10, 12)):
        d.text((mm(40), mm(100 + i * 7)), f"{pt} punti: Perché città più felici? 0123456789 € @ &", font=font(pt), fill=0)
    for i in range(11):                            # scala di grigi, dal bianco al nero
        d.rectangle([mm(40 + i * 14), mm(135), mm(53 + i * 14), mm(155)], fill=255 - round(i * 25.5))
        d.text((mm(46.5 + i * 14), mm(157)), f"{i * 10}%", font=font(8), fill=0, anchor="ma")
    for i, px in enumerate((1, 2, 4, 8)):          # linee sottili
        d.line([(mm(40), mm(170 + i * 5)), (mm(150), mm(170 + i * 5))], fill=0, width=px)
        d.text((mm(154), mm(170 + i * 5)), f"{px} punti di stampa", font=font(8), fill=0, anchor="lm")
    d.rectangle([mm(40), mm(195), mm(140), mm(245)], outline=0, width=6)
    d.text((mm(90), mm(220)), "100 × 50 mm esatti", font=font(12), fill=0, anchor="mm")
    return grey


def printable(full, back=False):
    """Ritaglia l'area stampabile. Il retro si ruota PRIMA: i margini alto e basso sono diversi."""
    img = (full.rotate(180) if back else full).crop((LEFT, TOP, LEFT + rt.W, TOP + rt.H))
    ImageDraw.Draw(img).rectangle([2, 2, rt.W - 3, rt.H - 3], outline=0, width=4)
    return img.convert("1")


def ink(img):
    """PIL: 1 = bianco; stampante: 1 = nero. Si inverte l'immagine, non i byte: il riempimento a fine riga resta bianco."""
    return ImageChops.invert(img).tobytes()


def wsl_run(*cmd, data=None):
    return subprocess.run(["wsl", "-d", "Ubuntu", "--", *cmd], input=data, cwd=ROOT, capture_output=True, check=True).stdout


def build_prn():
    front = printable(page("Pagina di prova, fronte", ["Misura i righelli: i numeri sono millimetri dal bordo del foglio.", "Il riquadro esterno è il limite stampabile dichiarato."]))
    back = printable(page("Pagina di prova, retro", ["Girando il foglio come un libro, questa pagina deve", "essere dritta come l'altra."]), back=True)
    h = rt.header(duplex=1)
    raster = rt.raster((h, ink(front)), (h, ink(back)))
    b = "native/brlaser/src"
    script = (f"set -e; o=/tmp/printguin-brlaser; g++ -std=c++11 -O2 -Inative/raster -o $o {b}/main.cc {b}/job.cc {b}/line.cc {b}/debug.cc "
              "native/raster/raster.cc; $o 1 '' prova 1 ''; rm $o")
    (ROOT / "tools" / ".run.sh").write_text(script, newline="\n")
    try:
        return wsl_run("sh", "tools/.run.sh", data=raster), front, back
    finally:
        (ROOT / "tools" / ".run.sh").unlink()


def send(printer, data):
    """Invia i byte cosi' come sono, senza passare dal driver Windows."""
    spool = ctypes.WinDLL("winspool.drv", use_last_error=True)

    class Doc(ctypes.Structure):
        _fields_ = [("name", w.LPWSTR), ("output", w.LPWSTR), ("type", w.LPWSTR)]

    def ok(r):
        if not r:
            raise ctypes.WinError(ctypes.get_last_error())

    h = w.HANDLE()
    ok(spool.OpenPrinterW(printer, ctypes.byref(h), None))
    try:
        # I driver Windows "Class Driver" sono di tipo v4: per loro i dati grezzi si chiamano XPS_PASS.
        ok(spool.StartDocPrinterW(h, 1, ctypes.byref(Doc("Pagina di prova", None, "XPS_PASS"))))
        ok(spool.StartPagePrinter(h))
        done = w.DWORD()
        ok(spool.WritePrinter(h, data, len(data), ctypes.byref(done)))
        if done.value != len(data):
            raise OSError(f"inviati {done.value} byte su {len(data)}")
        ok(spool.EndPagePrinter(h)); ok(spool.EndDocPrinter(h))
    finally:
        spool.ClosePrinter(h)


if __name__ == "__main__":
    a = argparse.ArgumentParser(); a.add_argument("file", type=Path); a.add_argument("--stampa", metavar="NOME")
    a = a.parse_args()
    prn, *_ = build_prn()
    a.file.write_bytes(prn); print(f"{a.file}: {len(prn)} byte, 2 pagine")
    if a.stampa:
        send(a.stampa, prn); print("inviato alla stampante")
