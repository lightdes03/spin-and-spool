"""Turn the Blender layers into app assets: make_assets.py <renders> <assets_out> <icon_out>"""
import json, os, shutil, sys
from PIL import Image

src, out, icon = sys.argv[1:4]
shutil.rmtree(out, ignore_errors=True)
os.makedirs(out); os.makedirs(os.path.dirname(icon), exist_ok=True)
meta = json.load(open(os.path.join(src, "meta.json")))
R = meta["hub_crop_px"]
Image.open(os.path.join(src, "base.png")).save(os.path.join(out, "base.png"), optimize=True)
m = Image.open(os.path.join(src, "labelmask.png")).getchannel("A")
Image.merge("LA", (Image.new("L", m.size, 255), m)).save(os.path.join(out, "labelmask.png"), optimize=True)
hubs = Image.open(os.path.join(src, "hubs.png"))
for i, (cx, cy) in enumerate(meta["hubs"]):
    hubs.crop((round(cx - R), round(cy - R), round(cx + R), round(cy + R))).save(os.path.join(out, f"hub{i}.png"))
meta["hubs"] = [[round(cx - R) + R, round(cy - R) + R] for cx, cy in meta["hubs"]]
json.dump(meta, open(os.path.join(out, "meta.json"), "w"))
# launcher icon: cassette on black with green reels
b = Image.open(os.path.join(src, "base.png")).convert("RGBA")
bg = Image.new("RGBA", b.size, (8, 8, 10, 255))
from PIL import ImageDraw
d = ImageDraw.Draw(bg)
for (cx, cy), rr in zip(meta["hubs"], (meta["pack_max_r"] * 0.8, meta["pack_max_r"] * 0.6)):
    d.ellipse((cx - rr, cy - rr, cx + rr, cy + rr), fill=(70, 230, 40, 255))
bg.alpha_composite(hubs); bg.alpha_composite(b)
cx, cy = meta["hubs"][0]
bg.crop((0, 120, 1080, 1800)).resize((192, 300)).crop((0, 54, 192, 246)).save(icon)
print("assets ok", R)

# ---------------- turntable (lock screen) ----------------
from PIL import ImageFilter
T = "tfull"
tm = json.load(open(os.path.join(T, "meta.json")))
Image.open(os.path.join(T, "base.png")).convert("RGB").save(os.path.join(out, "tt_base.png"), optimize=True)
a = Image.open(os.path.join(T, "arm.png")).convert("RGBA")
bb = a.getchannel("A").point(lambda v: 255 if v > 3 else 0).getbbox()
a.crop(bb).save(os.path.join(out, "tt_arm.png"), optimize=True)
tm["arm_at"] = [bb[0], bb[1]]
PAD, OFF = 40, (14, 20)
al = a.getchannel("A").crop((bb[0] - PAD, bb[1] - PAD, bb[2] + PAD, bb[3] + PAD)).filter(ImageFilter.GaussianBlur(11))
sh = Image.new("RGBA", al.size, (0, 0, 0, 0)); sh.putalpha(al.point(lambda v: int(v * 0.55)))
sh.save(os.path.join(out, "tt_armshadow.png"), optimize=True)
tm["shadow_at"] = [bb[0] - PAD + OFF[0], bb[1] - PAD + OFF[1]]
s = Image.open(os.path.join(T, "spindle.png")).convert("RGBA")
sb = s.getchannel("A").point(lambda v: 255 if v > 3 else 0).getbbox()
s.crop(sb).save(os.path.join(out, "tt_spindle.png"))
tm["spindle_at"] = [sb[0], sb[1]]
json.dump(tm, open(os.path.join(out, "tt_meta.json"), "w"))
print("turntable assets ok", bb, sb)
# grille tile (whole hole periods) to extend the grille upward on screens taller than 9:16
Image.open(os.path.join(T, "base.png")).convert("RGB").crop((0, 60, 1080, 60 + 26 * 8)).save(os.path.join(out, "tt_grille.png"), optimize=True)

# 3D picker icons for the settings screen: crop to the model (+ its soft shadow) and shrink
for src, name in (("hero_t/hero.png", "hero_vinyl.png"), ("hero_c/hero.png", "hero_cassette.png")):
    if os.path.exists(src):
        h = Image.open(src).convert("RGBA")
        bb = h.getchannel("A").point(lambda v: 255 if v > 24 else 0).getbbox()
        pad = 30
        h = h.crop((max(0, bb[0] - pad), max(0, bb[1] - pad), min(h.width, bb[2] + pad), min(h.height, bb[3] + pad)))
        h.thumbnail((560, 560), Image.LANCZOS)
        h.save(os.path.join(out, name), optimize=True)
