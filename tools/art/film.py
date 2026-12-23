"""The project page's film and picture, from what FilmTest left in app/build/film.
Usage: FILM=1 ./gradlew :app:testDebugUnitTest --tests '*FilmTest' ; python3 tools/art/film.py [pictures]
(needs Pillow with raqm, numpy, scipy, ffmpeg)"""
import pathlib, subprocess, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont, features
from scipy.io import wavfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
FILM = ROOT / "app/build/film"
RAW = ROOT / "app/src/main/res/raw"
OUT = ROOT / "docs/media"
OUT.mkdir(parents=True, exist_ok=True)
assert features.check("raqm")
FONTS = ROOT / "app/src/main/res/font"
font = lambda size, bold=False: ImageFont.truetype(str(FONTS / ("amiri_bold.ttf" if bold else "amiri_regular.ttf")), size)
GOLD, PAPER, FADED = (221, 181, 101), (240, 226, 196), (176, 152, 116)


def back(w, h):
    """Dark walnut, lighter in the middle."""
    y, x = np.mgrid[0:h, 0:w]
    d = np.hypot((x - w / 2) / w, (y - h / 2) / h)[..., None]
    grain = np.random.default_rng(3).normal(0, 1, (h, 1, 1)) * .8
    return Image.fromarray(np.clip(np.array([58, 34, 20]) * (1.1 - 1.15 * d) + grain, 0, 255).astype("uint8"))


def framed(on, picture, box):
    """The picture in a thin brass frame with a soft shadow."""
    x, y, w, h = box
    shade = Image.new("L", on.size, 0)
    ImageDraw.Draw(shade).rounded_rectangle((x - 4, y + 8, x + w + 4, y + h + 16), 26, fill=190)
    on.paste((0, 0, 0), mask=shade.filter(ImageFilter.GaussianBlur(16)))
    ImageDraw.Draw(on).rounded_rectangle((x - 3, y - 3, x + w + 2, y + h + 2), 25, fill=GOLD)
    hole = Image.new("L", (w * 2, h * 2), 0)
    ImageDraw.Draw(hole).rounded_rectangle((0, 0, w * 2 - 1, h * 2 - 1), 44, fill=255)
    on.paste(picture.resize((w, h), Image.LANCZOS), (x, y), hole.resize((w, h), Image.LANCZOS))


def write(d, xy, text, size, colour, bold=False, rtl=False, anchor="mm"):
    d.text(xy, text, font=font(size, bold), fill=colour, anchor=anchor, direction="rtl" if rtl else "ltr", language="ar" if rtl else "en")


def flourish(d, x, y, w):
    d.line((x - w, y, x - 12, y), fill=GOLD, width=2)
    d.line((x + 12, y, x + w, y), fill=GOLD, width=2)
    d.polygon([(x - 6, y), (x, y - 6), (x + 6, y), (x, y + 6)], fill=GOLD)


def collage():
    w, h = 2400, 2010
    sheet = back(w, h)
    d = ImageDraw.Draw(sheet)
    write(d, (w / 2, 92), "Librarium", 110, GOLD, True)
    flourish(d, w / 2, 172, 330)
    names = [("room", "المكتبة", "The library"), ("window", "النافذة", "The window"), ("book", "الكتاب", "A book"), ("watch", "وقت القراءة", "Reading time"), ("settings", "الإعدادات", "Settings"), ("night", "المصباح ليلًا", "Lamp out")]
    pw = 340
    ph = round(pw * 905 / 411)
    gap = (w - 6 * pw) // 7
    for row, tag in enumerate(("ar", "en")):
        top = 230 + row * (ph + 150)
        for i, (name, ar, en) in enumerate(names):
            col = 5 - i if tag == "ar" else i
            x = gap + col * (pw + gap)
            framed(sheet, Image.open(FILM / f"{tag}_{name}.png").convert("RGB"), (x, top, pw, ph))
            write(d, (x + pw / 2, top + ph + 58), ar if tag == "ar" else en, 46, PAPER, rtl=tag == "ar")
    sheet.save(OUT / "librarium.webp", quality=86, method=6)


SCENES = {
    "crow": ("غراب يزور النافذة", "A crow visits the window"),
    "window": ("النافذة: أضف كتبك وابحث", "The window: add and find books"),
    "shelf": ("اسحب أي رف ليتحرك", "Pull any shelf along"),
    "lamp": ("المصباح: الوضع الليلي", "The lamp: night reading"),
    "watch": ("الساعة: كم قرأت اليوم", "The watch: minutes read today"),
    "cigar": ("السيجار: إعادة الكتب لأماكنها", "The cigar: send the books home"),
    "statue": ("التمثال: الإعدادات", "The bust: settings"),
    "book": ("المس كتابًا ليقترب", "Touch a book to bring it near"),
}
FPS, RATE = 25, 48000


def film():
    events = [l.split() for l in (FILM / "events.txt").read_text().splitlines()]
    events = [(float(e[0]), e[1], e[2:]) for e in events]
    length = next(t for t, k, _ in events if k == "end")
    tail = 3.0
    # --- Sound: the app's own files, at the moments and loudness the app played them ---
    track = np.zeros(int((length + tail + 1) * RATE))

    def load(name):
        raw = subprocess.run(["ffmpeg", "-v", "error", "-i", RAW / f"{name.lower()}.ogg", "-f", "f32le", "-ac", "1", "-ar", str(RATE), "-"], capture_output=True, check=True).stdout
        return np.frombuffer(raw, "<f4")

    def lay(sound, at):
        i = int(at * RATE)
        n = min(len(sound), len(track) - i)
        track[i:i + n] += sound[:n]

    rubbing = False
    for t, kind, a in events:
        if kind != "sound":
            continue
        sound, volume, loop = load(a[0]), float(a[1]), a[2] == "-1"
        if a[0] == "SHELF_MOVE":  # the app follows the finger's speed; here an even pull, until the knock
            if rubbing:
                continue
            rubbing = True
            end = next(u for u, k, b in events if b[:1] == ["SHELF_STOP"])
            n = int((end - t) * RATE)
            sound = np.resize(sound, n) * np.interp(np.arange(n) / RATE, [0, .2, end - t - .4, end - t], [0, .8, .8, 0])
        elif loop:  # the watch ticks until it is closed
            end = next(u for u, k, _ in events if k == "back" and u > t) + .2
            n = int((end - t) * RATE)
            sound = np.resize(sound, n) * volume
            sound[-2400:] *= np.linspace(1, 0, 2400)
        else:
            sound = sound * volume
        lay(sound, t)
    track *= .89 / np.abs(track).max()
    wavfile.write(FILM / "track.wav", RATE, (track * 32767).astype("<i2"))

    # --- Pictures ---
    w, h = 1280, 720
    base = back(w, h)
    ph = 660
    pw = round(ph * 411 / 905 / 2) * 2
    px, py = (w - pw) // 2, 30
    framed(base, Image.new("RGB", (pw, ph)), (px, py, pw, ph))
    hole = Image.new("L", (pw * 2, ph * 2), 0)
    ImageDraw.Draw(hole).rounded_rectangle((0, 0, pw * 2 - 1, ph * 2 - 1), 44, fill=255)
    hole = hole.resize((pw, ph), Image.LANCZOS)
    cards = {}
    for name, (ar, en) in SCENES.items():
        card = base.copy()
        d = ImageDraw.Draw(card)
        left, right = px / 2, w - px / 2
        for x, text, rtl in ((right, ar, True), (left, en, False)):
            words, lines = text.split(), [""]
            for word in words:
                trial = (lines[-1] + " " + word).strip()
                if d.textlength(trial, font=font(44), direction="rtl" if rtl else "ltr") > px - 90 and lines[-1]:
                    lines.append(word)
                else:
                    lines[-1] = trial
            y = h / 2 - 32 * (len(lines) - 1)
            for i, line in enumerate(lines):
                write(d, (x, y + 64 * i), line, 44, PAPER, rtl=rtl)
            flourish(d, x, y - 62, 110)
        cards[name] = card
    end = back(w, h)
    d = ImageDraw.Draw(end)
    write(d, (w / 2, 250), "Librarium", 120, GOLD, True)
    flourish(d, w / 2, 350, 240)
    write(d, (w / 2, 420), "مكتبة فيكتورية لكتبك، تعمل بدون إنترنت", 44, PAPER, rtl=True)
    write(d, (w / 2, 490), "A Victorian library for your books, offline", 40, PAPER)
    write(d, (w / 2, 580), "github.com/hani-sul/librarium", 30, FADED)

    out = OUT / "librarium.mp4"
    pipe = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{w}x{h}", "-r", str(FPS), "-i", "-", "-i", FILM / "track.wav",
                             "-c:v", "libx264", "-crf", "21", "-preset", "medium", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k", "-shortest", "-movflags", "+faststart", out], stdin=subprocess.PIPE)
    last = None
    for i, path in enumerate(sorted((FILM / "frames").glob("*.jpg"))):
        t = i / FPS
        scene, began = [(a[0], u) for u, k, a in events if k == "scene" and u <= t + 1e-6][-1]
        picture = Image.open(path).convert("RGB")
        scale = pw / picture.width
        frame = cards[scene].copy()
        frame.paste(picture.resize((pw, ph), Image.LANCZOS), (px, py), hole)
        finger = None
        for u, k, a in events:
            if k == "touch" and 0 <= t - u < .45:
                finger = (int(a[0]), int(a[1]), 1 - (t - u) / .45)
            if k == "drag":
                stop = next(v for v, kk, _ in events if kk == "release")
                if u <= t < stop:
                    f = .12 + .676 * (t - u) / (stop - u)
                    finger = (int(a[0]) + f * (int(a[2]) - int(a[0])), int(a[1]), 1)
        if finger:
            x, y, s = finger
            dot = Image.new("L", (w, h), 0)
            cx, cy = px + x * scale, py + y * scale
            ImageDraw.Draw(dot).ellipse((cx - 15, cy - 15, cx + 15, cy + 15), fill=int(150 * s))
            frame.paste((255, 240, 205), mask=dot.filter(ImageFilter.GaussianBlur(2)))
        pipe.stdin.write(frame.tobytes())
        last = frame
    for i in range(int(tail * FPS)):
        pipe.stdin.write(Image.blend(last, end, min(1, i / 12)).tobytes())
    pipe.stdin.close()
    if pipe.wait():
        sys.exit("ffmpeg failed")
    # A silent, moving picture for the page itself: GitHub plays no film inside a README.
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", "3", "-t", "15", "-i", out, "-vf", "fps=10,scale=800:-2", "-an", "-c:v", "libwebp_anim", "-quality", "60", "-loop", "0", OUT / "film.webp"], check=True)


if __name__ == "__main__":
    collage()
    if "pictures" not in sys.argv:
        film()
