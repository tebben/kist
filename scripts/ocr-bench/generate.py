#!/usr/bin/env python3
"""Generates the synthetic OCR bench set: scripts/ocr-bench/set/*.jpg|png + truth.txt.

Every image is rendered from known text, so the ground truth is exact. Receipts are "photographed": laid on a table,
turned, put in perspective, shaded, blurred, noised and JPEG-compressed, one of them upside down and one faded like old
thermal paper. Nothing here comes from a real person; the set can be committed and shared.

Only needed to change the set; the images are committed. Needs Pillow + NumPy and the Liberation / Noto fonts
(Arch: ttf-liberation, noto-fonts). Seeded, so a re-run gives the same pictures on the same Pillow version.

    python3 scripts/ocr-bench/generate.py
"""
import math
import random
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = Path(__file__).resolve().parent / "set"
FONT_DIRS = [Path("/usr/share/fonts/liberation"), Path("/usr/share/fonts/noto"), Path("/usr/share/fonts/TTF")]


def font(name, size):
    for d in FONT_DIRS:
        p = d / name
        if p.exists():
            return ImageFont.truetype(str(p), size)
    raise SystemExit(f"Font {name} not found in {FONT_DIRS}")


MONO = "LiberationMono-Regular.ttf"
MONO_BOLD = "LiberationMono-Bold.ttf"
NOTO_MONO = "NotoSansMono-Regular.ttf"
NOTO_MONO_BOLD = "NotoSansMono-Bold.ttf"
SANS = "NotoSans-Regular.ttf"
SANS_BOLD = "NotoSans-Bold.ttf"
SERIF = "LiberationSerif-Regular.ttf"
SERIF_BOLD = "LiberationSerif-Bold.ttf"


# ── Text helpers ────────────────────────────────────────────────────────────

def euro(cents):
    return f"{cents // 100},{cents % 100:02d}"


def cols(left, right, width):
    gap = max(1, width - len(left) - len(right))
    return left + " " * gap + right


def center(text, width):
    pad = max(0, (width - len(text)) // 2)
    return " " * pad + text


def item_lines(items, width):
    """items: (name, qty, unit_cents); returns printed lines and the total in cents."""
    lines, total = [], 0
    for name, qty, unit in items:
        cents = qty * unit
        total += cents
        if qty > 1:
            lines.append(cols(name, "", width).rstrip())
            lines.append(cols(f"  {qty} x {euro(unit)}", euro(cents), width))
        else:
            lines.append(cols(name, euro(cents), width))
    return lines, total


# ── Rendering ───────────────────────────────────────────────────────────────

def render_paper(lines, width_px, font_name, size, bold_name=None, bold_lines=(), ink=25, paper=(250, 248, 242),
                 margin=40, line_gap=1.35, big_lines=()):
    f = font(font_name, size)
    fb = font(bold_name or font_name, size)
    fbig = font(bold_name or font_name, int(size * 1.5))
    heights = [int((size * 1.5 if i in big_lines else size) * line_gap) for i in range(len(lines))]
    h = margin * 2 + sum(heights)
    img = Image.new("RGB", (width_px, h), paper)
    d = ImageDraw.Draw(img)
    y = margin
    for i, line in enumerate(lines):
        fo = fbig if i in big_lines else (fb if i in bold_lines else f)
        if i in big_lines:
            w = d.textlength(line.strip(), font=fo)
            d.text(((width_px - w) / 2, y), line.strip(), font=fo, fill=(ink, ink, ink))
        else:
            d.text((margin, y), line, font=fo, fill=(ink, ink, ink))
        y += heights[i]
    return img


def fade(img, rng, strength):
    """Old thermal paper: ink lifts unevenly, grey instead of black."""
    a = np.asarray(img).astype(np.float32)
    h, w, _ = a.shape
    patch = rng.random((max(2, h // 60), max(2, w // 60))).astype(np.float32)
    mask = np.asarray(Image.fromarray((patch * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)) / 255.0
    lift = strength * (0.55 + 0.45 * mask)[..., None]
    paper = np.array([250, 248, 242], np.float32)
    a = a + (paper - a) * lift
    speck = rng.random((h, w)) < 0.02 * strength
    a[speck] = paper
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))


def perspective_coeffs(src, dst):
    """Coefficients for Image.transform(PERSPECTIVE) mapping output dst quad back to input src quad."""
    m = []
    for (x, y), (u, v) in zip(dst, src):
        m.append([x, y, 1, 0, 0, 0, -u * x, -u * y])
        m.append([0, 0, 0, x, y, 1, -v * x, -v * y])
    b = np.array(src).reshape(8)
    return np.linalg.solve(np.array(m, np.float64), b).tolist()


def table(w, h, rng, kind):
    if kind == "wood":
        base = np.array([120, 86, 58], np.float32)
        y = np.arange(h)[:, None]
        grain = 14 * np.sin(y / 9.0 + 3 * np.sin(np.arange(w)[None, :] / 140.0))
        a = base + grain[..., None] + rng.normal(0, 6, (h, w, 1))
    elif kind == "dark":
        a = np.full((h, w, 3), 52, np.float32) + rng.normal(0, 5, (h, w, 1))
    else:  # light counter
        a = np.full((h, w, 3), 205, np.float32) * np.array([1.0, 0.98, 0.94]) + rng.normal(0, 4, (h, w, 1))
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))


def photograph(paper, rng, *, canvas=(1500, 2000), table_kind="wood", angle=0.0, tilt=0.06, shade=0.25,
               blur=0.6, noise=4.0, upside_down=False, fill=0.82):
    cw, ch = canvas
    pw, ph = paper.size
    scale = min(cw * fill / pw, ch * fill / ph)
    paper = paper.resize((int(pw * scale), int(ph * scale)), Image.LANCZOS)
    pw, ph = paper.size
    # Put the paper in perspective: the far edge (top) narrower, corners jittered.
    jit = lambda: rng.uniform(-0.015, 0.015) * pw
    ox, oy = (cw - pw) / 2, (ch - ph) / 2
    inset = tilt * pw
    dst = [(ox + inset + jit(), oy + jit()), (ox + pw - inset + jit(), oy + jit()),
           (ox + pw + jit(), oy + ph + jit()), (ox + jit(), oy + ph + jit())]
    src = [(0, 0), (pw, 0), (pw, ph), (0, ph)]
    coeffs = perspective_coeffs(src, dst)
    warped = paper.transform((cw, ch), Image.PERSPECTIVE, coeffs, Image.BICUBIC)
    mask = Image.new("L", (pw, ph), 255).transform((cw, ch), Image.PERSPECTIVE, coeffs, Image.BICUBIC)
    shadow = mask.filter(ImageFilter.GaussianBlur(18)).point(lambda v: int(v * 0.45))
    img = table(cw, ch, rng, table_kind)
    img.paste(Image.new("RGB", (cw, ch), (0, 0, 0)), (14, 18), shadow)
    img.paste(warped, (0, 0), mask)
    img = img.rotate(angle, resample=Image.BICUBIC, fillcolor=img.getpixel((5, 5)))
    # Light falls off across the shot (a hand or phone shadow on one side).
    a = np.asarray(img).astype(np.float32)
    gx = np.linspace(0, 1, cw)[None, :]
    gy = np.linspace(0, 1, ch)[:, None]
    phase = rng.uniform(0, math.pi * 2)
    light = 1.0 - shade * (0.5 + 0.5 * np.cos(phase + 2.2 * gx + 1.3 * gy))
    a *= light[..., None]
    a += rng.normal(0, noise, a.shape)
    img = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))
    if blur:
        img = img.filter(ImageFilter.GaussianBlur(blur))
    if upside_down:
        img = img.rotate(180)
    return img


# ── The set ─────────────────────────────────────────────────────────────────

def receipts(rng):
    out = []
    W = 34

    # r01 Albert Heijn, clean and straight-on.
    items = [("AH Halfvolle melk 1,5L", 1, 159), ("Volkoren brood heel", 1, 239), ("Bananen tros", 1, 189),
             ("AH Pindakaas 600g", 1, 349), ("Komkommer", 2, 79), ("Jonge kaas 48+ plakken", 1, 429),
             ("Spa rood 1,5L", 3, 99), ("Pasta penne 500g", 2, 115)]
    il, total = item_lines(items, W)
    lines = ["Albert Heijn", center("Frederik Hendriklaan 112", W), center("2582 BV 's-Gravenhage", W),
             center("Tel 070-3501234", W), "", cols("OMSCHRIJVING", "BEDRAG", W), "-" * W, *il, "-" * W,
             cols(f"{sum(i[1] for i in items)} SUBTOTAAL", euro(total), W), cols("TOTAAL", euro(total), W), "",
             cols("BETAALD MET PIN", euro(total), W), cols("BTW 9%", euro(round(total * 9 / 109)), W), "",
             cols("12-11-2026", "17:42", W), cols("Kassa 4  Bon 0178", "Filiaal 1427", W), "",
             center("Bedankt en tot ziens!", W)]
    out.append(dict(id="r01-ah-clean", type="RECEIPT", lang="nl", lines=lines, big=(0,),
                    render=dict(font=MONO, bold=MONO_BOLD, size=26, width=640),
                    photo=dict(table_kind="light", angle=0.5, tilt=0.02, shade=0.08, blur=0.3, noise=2.5),
                    store="Albert Heijn", total=total, date="2026-11-12",
                    fields=["Albert Heijn", euro(total), "12-11-2026", "Pindakaas", "Frederik Hendriklaan 112"]))

    # r02 Coolblue, electronics with a serial number, on a wooden table at an angle.
    total = 64900
    lines = ["Coolblue B.V.", center("Weena 664, 3012 CN Rotterdam", W), center("KvK 24291457", W), "",
             "KASSABON", "Bestelnummer 9481-22713", "Datum 03-12-2026 14:08", "-" * W,
             "Bose QC Ultra Zwart", cols("  Art.Nr. 931455", euro(total), W), "  S/N SX74HY21CE", "-" * W,
             cols("TOTAAL EUR", euro(total), W), cols("Waarvan BTW 21%", euro(round(total * 21 / 121)), W), "",
             cols("iDEAL", euro(total), W), "", "Garantie: 2 jaar fabrieksgarantie", center("coolblue.nl", W)]
    out.append(dict(id="r02-coolblue-serial", type="RECEIPT", lang="nl", lines=lines, big=(0,),
                    render=dict(font=MONO, bold=MONO_BOLD, size=26, width=640),
                    photo=dict(table_kind="wood", angle=-4.0, tilt=0.08, shade=0.3, blur=0.7, noise=4.0),
                    store="Coolblue B.V.", total=total, date="2026-12-03",
                    fields=["Coolblue", "649,00", "03-12-2026", "SX74HY21CE", "931455", "9481-22713"]))

    # r03 Jumbo, faded thermal paper.
    items = [("Jumbo Volle yoghurt 1L", 1, 145), ("Kipfilet 600g", 1, 699), ("Broccoli", 1, 129),
             ("Rode paprika 3st", 1, 219), ("Halfvolle melk 2L", 1, 205), ("Hagelslag puur", 1, 279),
             ("Appelsap 1,5L", 2, 169), ("Spaghetti 1kg", 1, 189)]
    il, total = item_lines(items, W)
    lines = ["JUMBO", center("Jumbo Leiden Stevenshof", W), center("Stevensbloem 10", W), "", *il, "-" * W,
             cols("Totaal", euro(total), W), cols("Pinbetaling", euro(total), W), "",
             cols("BTW  9%", euro(round(total * 9 / 109)), W), "", cols("28-11-2026 19:03", "Bonnr 3321", W),
             center("Bedankt voor je bezoek", W)]
    out.append(dict(id="r03-jumbo-faded", type="RECEIPT", lang="nl", lines=lines, big=(0,),
                    render=dict(font=NOTO_MONO, bold=NOTO_MONO_BOLD, size=24, width=600, ink=70),
                    fade=0.55,
                    photo=dict(table_kind="dark", angle=2.0, tilt=0.05, shade=0.25, blur=0.6, noise=5.0),
                    store="JUMBO", total=total, date="2026-11-28",
                    fields=["Jumbo", euro(total), "28-11-2026", "Hagelslag", "Kipfilet"]))

    # r04 Lisbon café, Portuguese, slight blur.
    items = [("Pastel de nata", 4, 130), ("Galao", 2, 160), ("Bica", 1, 90), ("Tosta mista", 1, 450),
             ("Agua 0,5L", 1, 150)]
    il, total = item_lines(items, W)
    lines = ["Pastelaria Aloma", center("Rua Francisco Metrass 67", W), center("1350-139 Lisboa", W),
             center("NIF 507412345", W), "", "FATURA SIMPLIFICADA FS 2026/1834", "", *il, "-" * W,
             cols("TOTAL EUR", euro(total), W), cols("IVA 13%", euro(round(total * 13 / 113)), W),
             cols("Multibanco", euro(total), W), "", "Data 07/10/2026 10:24", center("Obrigado e volte sempre", W)]
    out.append(dict(id="r04-lisboa-pt", type="RECEIPT", lang="pt", lines=lines, big=(0,),
                    render=dict(font=MONO, bold=MONO_BOLD, size=26, width=640),
                    photo=dict(table_kind="light", angle=-2.5, tilt=0.06, shade=0.2, blur=1.3, noise=4.0),
                    store="Pastelaria Aloma", total=total, date="2026-10-07",
                    fields=["Pastelaria Aloma", euro(total), "07/10/2026", "Pastel de nata", "1834"]))

    # r05 Decathlon, photographed upside down (no EXIF hint).
    items = [("Hardloopjack reflecterend", 1, 2499), ("Wandelsokken 2-pack", 1, 1299), ("Zonnebrand SPF50 100ml", 1, 699),
             ("Yogamat 8mm", 2, 599), ("Drinkfles 750ml", 1, 399)]
    il, total = item_lines(items, W)
    lines = ["DECATHLON", center("Decathlon Delft", W), center("Olof Palmestraat 10", W), "", "KASSABON", *il,
             "-" * W, cols("TOTAAL", euro(total), W), cols("PIN", euro(total), W),
             cols("BTW 21%", euro(round(total * 21 / 121)), W), "", cols("15-12-2026", "11:37", W),
             center("Retour binnen 365 dagen", W)]
    out.append(dict(id="r05-decathlon-upside-down", type="RECEIPT", lang="nl", lines=lines, big=(0,),
                    render=dict(font=MONO, bold=MONO_BOLD, size=26, width=640),
                    photo=dict(table_kind="wood", angle=3.0, tilt=0.05, shade=0.2, blur=0.6, noise=4.0,
                               upside_down=True),
                    store="DECATHLON", total=total, date="2026-12-15",
                    fields=["Decathlon", euro(total), "15-12-2026", "Wandelsokken", "Yogamat"]))

    # r06 HEMA, long receipt (tall, many lines; small once downscaled for the vision model).
    names = ["Rookworst", "Tompouce", "Ontbijtkoek", "Theedoek", "Sokken 3-pack", "Batterijen AA 8st",
             "Notitieboek A5", "Gelpen blauw", "Washandjes 2st", "Kaars wit", "Servetten 20st", "Plakband",
             "Pleisters", "Shampoo 300ml", "Tandpasta", "Handzeep", "Kerstbal goud", "Cadeaupapier", "Lijm stick",
             "USB-C kabel 1m"]
    items = [(n, rng.choice([1, 1, 1, 2]), rng.randrange(99, 1299)) for n in names]
    il, total = item_lines(items, W)
    lines = ["HEMA", center("HEMA Amsterdam Kalverstraat", W), center("Kalverstraat 212", W), "", *il, "-" * W,
             cols("TOTAAL", euro(total), W), cols("Pin", euro(total), W),
             cols("BTW 21%", euro(round(total * 21 / 121)), W), "", cols("19-12-2026", "16:55", W),
             cols("Bon 7731", "Kassa 2", W), center("hema.nl", W)]
    out.append(dict(id="r06-hema-long", type="RECEIPT", lang="nl", lines=lines, big=(0,),
                    render=dict(font=MONO, bold=MONO_BOLD, size=24, width=600),
                    photo=dict(canvas=(1200, 2600), table_kind="dark", angle=-1.0, tilt=0.03, shade=0.15, blur=0.5,
                               noise=3.5, fill=0.9),
                    store="HEMA", total=total, date="2026-12-19",
                    fields=["HEMA", euro(total), "19-12-2026", "Rookworst", "Tompouce", "USB-C kabel"]))

    # r07 German bakery, umlauts, Summe.
    items = [("Brezel", 3, 85), ("Roggenbrot 750g", 1, 395), ("Käsekuchen Stück", 2, 320), ("Kaffee groß", 1, 310)]
    il, total = item_lines(items, W)
    lines = ["Bäckerei Müller", center("Königstraße 18", W), center("50667 Köln", W), "", *il, "-" * W,
             cols("SUMME EUR", euro(total), W), cols("Bar", "20,00", W), cols("Rückgeld", euro(2000 - total), W),
             cols("MwSt 7%", euro(round(total * 7 / 107)), W), "", "02.11.2026 08:12", center("Vielen Dank!", W)]
    out.append(dict(id="r07-baeckerei-de", type="RECEIPT", lang="de", lines=lines, big=(0,),
                    render=dict(font=NOTO_MONO, bold=NOTO_MONO_BOLD, size=26, width=640),
                    photo=dict(table_kind="light", angle=1.5, tilt=0.07, shade=0.3, blur=0.7, noise=4.0),
                    store="Bäckerei Müller", total=total, date="2026-11-02",
                    fields=["Bäckerei Müller", euro(total), "02.11.2026", "Käsekuchen", "Königstraße"]))

    # r08 Shell, fuel, strong shadow over half the receipt.
    total = 8743
    lines = ["Shell Station A4 Rijswijk", center("Lange Kleiweg 70, 2288 GK Rijswijk", W), "", "KASSABON",
             "Pomp 6  Euro 95 E10", cols("  42,15 L x 2,074", euro(total), W), "-" * W,
             cols("TOTAAL", euro(total), W), cols("Maestro", euro(total), W),
             cols("BTW 21%", euro(round(total * 21 / 121)), W), "", cols("21-11-2026", "07:48", W),
             "Transactie 004417", center("Goede reis!", W)]
    out.append(dict(id="r08-shell-shadow", type="RECEIPT", lang="nl", lines=lines, big=(),
                    render=dict(font=MONO, bold=MONO_BOLD, size=26, width=640),
                    photo=dict(table_kind="dark", angle=-3.0, tilt=0.06, shade=0.55, blur=0.6, noise=5.0),
                    store="Shell Station A4 Rijswijk", total=total, date="2026-11-21",
                    fields=["Shell", euro(total), "21-11-2026", "Euro 95", "42,15"]))

    # r09 IKEA, article numbers, strong perspective.
    items = [("BILLY Boekenkast 80x202", 1, 3999), ("KNAGGLIG Doos 2st", 2, 499), ("TERTIAL Bureaulamp", 1, 1499),
             ("LACK Wandplank 110cm", 1, 2499)]
    il, total = item_lines(items, W)
    lines = ["IKEA Delft", center("Olof Palmestraat 1, Delft", W), "", "Art.Nr. 503.208.05", *il[:1],
             "Art.Nr. 203.216.37", *il[1:3], "Art.Nr. 202.003.25", *il[3:4], "Art.Nr. 404.217.84", *il[4:],
             "-" * W, cols("TOTAAL", euro(total), W), cols("Pin", euro(total), W), "",
             cols("06-12-2026", "13:21", W), center("Bedankt voor je aankoop", W)]
    out.append(dict(id="r09-ikea-perspective", type="RECEIPT", lang="nl", lines=lines, big=(0,),
                    render=dict(font=MONO, bold=MONO_BOLD, size=26, width=640),
                    photo=dict(table_kind="wood", angle=6.0, tilt=0.16, shade=0.3, blur=0.8, noise=4.5),
                    store="IKEA Delft", total=total, date="2026-12-06",
                    fields=["IKEA", euro(total), "06-12-2026", "BILLY", "503.208.05"]))
    return out


def documents(rng):
    out = []
    # d01 Dutch letter from the municipality.
    lines = ["Gemeente Delft", "Postbus 78, 2600 ME Delft", "",
             "Dhr. P. Bakker", "Molenstraat 31", "2611 KA Delft", "",
             "Datum: 4 december 2026", "Kenmerk: AFV-2026-08812", "Onderwerp: Wijziging ophaaldagen afval", "",
             "Beste heer Bakker,", "",
             "Vanaf 1 januari 2027 halen wij het restafval op",
             "elke tweede dinsdag op. Het papier en karton",
             "halen wij op de eerste woensdag van de maand op.",
             "Zet uw container voor 07:30 uur aan de straat.", "",
             "Heeft u vragen? Bel ons op 14 015 of kijk op",
             "delft.nl/afval.", "", "Met vriendelijke groet,", "", "Afdeling Stadsbeheer"]
    out.append(dict(id="d01-gemeente-brief", type="DOCUMENT", lang="nl", lines=lines, big=(),
                    render=dict(font=SANS, bold=SANS_BOLD, size=28, width=1100, margin=90, line_gap=1.5),
                    photo=dict(canvas=(1700, 2200), table_kind="light", angle=-1.5, tilt=0.04, shade=0.2, blur=0.6,
                               noise=3.5, fill=0.88),
                    fields=["AFV-2026-08812", "4 december 2026", "1 januari 2027", "07:30", "Stadsbeheer"]))

    # d02 English invoice with a small table.
    W = 56
    lines = ["Northwind Studio Ltd", "12 Canal Street, Manchester M1 3HW", "", "INVOICE NO. NW-2026-0457",
             "Invoice date: 30/11/2026", "Due date: 30/12/2026", "", "Bill to: Kist Labs, Leiden", "",
             cols("Description", "Amount", W), "-" * W, cols("Logo design (fixed fee)", "EUR 1.250,00", W),
             cols("Brand guidelines PDF", "EUR 480,00", W), cols("Revisions 3 h x 65,00", "EUR 195,00", W), "-" * W,
             cols("Subtotal", "EUR 1.925,00", W), cols("VAT reverse charged", "EUR 0,00", W),
             cols("Total due", "EUR 1.925,00", W), "", "IBAN GB29 NWBK 6016 1331 9268 19"]
    out.append(dict(id="d02-invoice-en", type="RECEIPT", lang="en", lines=lines, big=(),
                    render=dict(font=MONO, bold=MONO_BOLD, size=24, width=1050, margin=80, line_gap=1.45),
                    photo=dict(canvas=(1700, 2200), table_kind="wood", angle=2.0, tilt=0.06, shade=0.25, blur=0.7,
                               noise=4.0, fill=0.86),
                    store="Northwind Studio Ltd", total=192500, date="2026-11-30",
                    fields=["Northwind Studio", "NW-2026-0457", "1.925,00", "30/11/2026", "GB29 NWBK 6016 1331 9268 19"]))

    # t01 Concert ticket.
    lines = ["TICKET", "VÖLKER - Live in concert", "Ziggo Dome, Amsterdam", "", "Zaterdag 13 februari 2027",
             "Deuren 18:30   Aanvang 20:00", "", "Vak 112   Rij 14   Stoel 9", "Prijs EUR 64,50 incl. servicekosten",
             "", "Bestelnummer TM-88213-4471", "Barcode 4 711 822 109 337"]
    out.append(dict(id="t01-concert-ticket", type="TICKET", lang="nl", lines=lines, big=(0, 1),
                    render=dict(font=SANS, bold=SANS_BOLD, size=30, width=1000, margin=70, line_gap=1.5),
                    photo=dict(canvas=(1800, 1400), table_kind="dark", angle=-2.0, tilt=0.05, shade=0.25, blur=0.6,
                               noise=4.0, fill=0.85),
                    fields=["VÖLKER", "Ziggo Dome", "13 februari 2027", "20:00", "Rij 14", "TM-88213-4471"]))
    return out


def screenshot():
    """A phone screenshot (1080×2400 PNG) of a chat: the kind of screenshot people save to remember a plan."""
    msgs = [("in", "Marieke", ["Zullen we zaterdag om 14:00", "bij Café Het Paleis afspreken?"], "11:52"),
            ("out", None, ["Top! Ik reserveer een tafel", "voor 4 personen."], "11:58"),
            ("in", "Marieke", ["Adres is Lange Voorhout 9,", "Den Haag. Neem jij de", "cadeaubon mee?"], "12:03"),
            ("out", None, ["Ja, bon van € 25,00 ligt al klaar."], "12:05"),
            ("in", "Marieke", ["Fijn, tot zaterdag 19 december!"], "12:06")]
    lines = ["12:41", "Marieke Smit", "online"]
    img = Image.new("RGB", (1080, 2400), (236, 229, 221))
    d = ImageDraw.Draw(img)
    d.rectangle((0, 0, 1080, 100), fill=(7, 94, 84))
    d.text((48, 26), "12:41", font=font(SANS_BOLD, 40), fill=(255, 255, 255))
    d.rectangle((0, 100, 1080, 280), fill=(7, 94, 84))
    d.ellipse((40, 130, 160, 250), fill=(180, 200, 196))
    d.text((190, 135), "Marieke Smit", font=font(SANS_BOLD, 54), fill=(255, 255, 255))
    d.text((190, 205), "online", font=font(SANS, 38), fill=(210, 235, 230))
    body, small, name_f = font(SANS, 44), font(SANS, 32), font(SANS_BOLD, 36)
    y = 340
    for side, who, text, time in msgs:
        h = 40 + 62 * len(text) + 50 + (48 if who else 0)
        width = max(d.textlength(t, font=body) for t in text) + 120
        x0 = 50 if side == "in" else 1030 - width
        d.rounded_rectangle((x0, y, x0 + width, y + h), 28, fill=(255, 255, 255) if side == "in" else (220, 248, 198))
        ty = y + 24
        if who:
            d.text((x0 + 36, ty), who, font=name_f, fill=(200, 80, 60))
            lines.append(who)
            ty += 48
        for t in text:
            d.text((x0 + 36, ty), t, font=body, fill=(25, 25, 25))
            lines.append(t)
            ty += 62
        d.text((x0 + width - 110, y + h - 52), time, font=small, fill=(120, 120, 120))
        lines.append(time)
        y += h + 36
    d.rectangle((0, 2250, 1080, 2400), fill=(245, 245, 245))
    d.rounded_rectangle((30, 2275, 1050, 2375), 50, fill=(255, 255, 255))
    d.text((90, 2300), "Bericht", font=body, fill=(150, 150, 150))
    lines.append("Bericht")
    return dict(id="s01-chat-screenshot", type="SCREENSHOT", lang="nl", lines=lines, image=img, png=True,
                fields=["Marieke", "14:00", "Café Het Paleis", "Lange Voorhout 9", "25,00", "19 december"])


def main():
    rng = np.random.default_rng(20261220)
    prng = random.Random(20261220)
    OUT.mkdir(parents=True, exist_ok=True)
    for old in OUT.glob("*"):
        old.unlink()
    cases = receipts(prng) + documents(prng) + [screenshot()]
    truth = ["# OCR bench ground truth, written by scripts/ocr-bench/generate.py; parsed by OcrBenchSet.parse.", ""]
    for c in cases:
        if "image" in c:
            img = c["image"]
        else:
            r = c["render"]
            paper = render_paper(c["lines"], r["width"], r["font"], r["size"], r.get("bold"),
                                 big_lines=c.get("big", ()), ink=r.get("ink", 25), margin=r.get("margin", 40),
                                 line_gap=r.get("line_gap", 1.35))
            if c.get("fade"):
                paper = fade(paper, rng, c["fade"])
            img = photograph(paper, rng, **c["photo"])
        name = c["id"] + (".png" if c.get("png") else ".jpg")
        if c.get("png"):
            img.save(OUT / name, optimize=True)
        else:
            img.save(OUT / name, quality=84, optimize=True)
        truth.append(f"== {c['id']}")
        truth.append(f"file: {name}")
        truth.append(f"type: {c['type']}")
        truth.append(f"lang: {c['lang']}")
        truth.append(f"size: {img.size[0]}x{img.size[1]}")
        truth.append(f"png: {'yes' if c.get('png') else 'no'}")
        if "store" in c:
            truth.append(f"facts: {c['store']} | € {euro(c['total'])} | {c['date']}")
        truth.extend(f"field: {f}" for f in c["fields"])
        truth.append("text:")
        truth.extend(l.strip() for l in c["lines"])
        truth.append("")
        print(f"{name:34s} {img.size[0]}x{img.size[1]}  {(OUT / name).stat().st_size // 1024} KB")
    (OUT / "truth.txt").write_text("\n".join(truth))


if __name__ == "__main__":
    main()
