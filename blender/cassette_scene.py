"""Realistic clear compact cassette (portrait, head on the right) rendered as layers for the app.
Run: blender -b --factory-startup -P cassette_scene.py -- <outdir> <res_percent> <samples> [passes]
Passes: base (shell, label, head parts; no reels or hubs), hubs, label (label mask), meta.json.
The tape packs and tape strands are drawn by the app so they can grow and shrink with the song.
"""
import bpy, bmesh, json, math, os, sys
from mathutils import Vector
from bpy_extras.object_utils import world_to_camera_view

argv = sys.argv[sys.argv.index("--") + 1:]
OUT = os.path.abspath(argv[0]); PCT = int(argv[1]); SAMPLES = int(argv[2])
PASSES = argv[3].split(",") if len(argv) > 3 else ["base", "hubs", "label"]
os.makedirs(OUT, exist_ok=True)
sc = bpy.context.scene
for o in list(bpy.data.objects):
    bpy.data.objects.remove(o, do_unlink=True)

def mat(name, color=(0.8, 0.8, 0.8), metal=0.0, rough=0.4, trans=0.0, ior=1.5, coat=0.0, aniso=0.0):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*color, 1)
    b.inputs["Metallic"].default_value = metal
    b.inputs["Roughness"].default_value = rough
    b.inputs["IOR"].default_value = ior
    b.inputs["Transmission Weight"].default_value = trans
    b.inputs["Coat Weight"].default_value = coat
    if aniso and "Anisotropic" in b.inputs:
        b.inputs["Anisotropic"].default_value = aniso
    return m

M = dict(
    clear=mat("clear", (0.96, 0.98, 1.0), rough=0.015, trans=1.0, ior=1.5),
    frost=mat("frost", (0.9, 0.93, 0.97), rough=0.12, trans=1.0, ior=1.5),
    smoke=mat("smoke", (0.02, 0.02, 0.025), rough=0.08, coat=0.8),
    copper=mat("copper", (0.95, 0.55, 0.42), metal=1.0, rough=0.22),
    steel=mat("steel", (0.8, 0.8, 0.82), metal=1.0, rough=0.18),
    brass=mat("brass", (0.95, 0.75, 0.42), metal=1.0, rough=0.25),
    felt=mat("felt", (0.12, 0.12, 0.13), rough=0.95),
    white=mat("white", (0.92, 0.92, 0.9), rough=0.3),
    label=mat("label", (0.97, 0.96, 0.93), rough=0.6),
    orange=mat("orange", (1.0, 0.42, 0.05), rough=0.25, coat=0.5),
)

def setmat(o, m):
    o.data.materials.clear(); o.data.materials.append(m)

def smooth(o):
    for p in o.data.polygons:
        p.use_smooth = True

def box(name, size, loc, m, bevel=0.0, seg=3, shell=0.0, rot=None):
    bpy.ops.mesh.primitive_cube_add(size=1, location=loc)
    o = bpy.context.object; o.name = name; o.scale = size
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    if rot is not None:
        o.rotation_euler[2] = rot
    if bevel:
        md = o.modifiers.new("bev", "BEVEL"); md.width = bevel; md.segments = seg; smooth(o)
        md.harden_normals = False
    if shell:
        md = o.modifiers.new("sol", "SOLIDIFY"); md.thickness = shell; md.offset = -1
    setmat(o, m)
    return o

def cyl(name, r, h, loc, m, verts=64, bevel=0.0, rot=(0, 0, 0)):
    bpy.ops.mesh.primitive_cylinder_add(radius=r, depth=h, location=loc, vertices=verts, rotation=rot)
    o = bpy.context.object; o.name = name
    if bevel:
        md = o.modifiers.new("bev", "BEVEL"); md.width = bevel; md.segments = 3; md.limit_method = "ANGLE"
    smooth(o); setmat(o, m)
    return o

def cut(o, cutter, op="DIFFERENCE"):
    md = o.modifiers.new("b", "BOOLEAN"); md.object = cutter; md.operation = op
    cutter.hide_render = True; cutter.hide_viewport = True

def ring(name, r_out, r_in, h, loc, m, verts=96, bevel=0.0):
    o = cyl(name, r_out, h, loc, m, verts=verts)
    c = cyl(name + "_c", r_in, h * 4, loc, m, verts=verts)
    cut(o, c)
    if bevel:
        md = o.modifiers.new("bev", "BEVEL"); md.width = bevel; md.segments = 2; md.limit_method = "ANGLE"
    return o

def prism(name, pts, z0, z1, m, bevel=0.0):
    """Extrude a 2D outline (list of (x, y)) between z0 and z1."""
    me = bpy.data.meshes.new(name); bm = bmesh.new()
    bot = [bm.verts.new((x, y, z0)) for x, y in pts]
    top = [bm.verts.new((x, y, z1)) for x, y in pts]
    bm.faces.new(bot[::-1]); bm.faces.new(top)
    n = len(pts)
    for i in range(n):
        bm.faces.new((bot[i], bot[(i + 1) % n], top[(i + 1) % n], top[i]))
    bm.to_mesh(me); bm.free()
    o = bpy.data.objects.new(name, me); sc.collection.objects.link(o)
    if bevel:
        md = o.modifiers.new("bev", "BEVEL"); md.width = bevel; md.segments = 3; md.limit_method = "ANGLE"
    smooth(o); setmat(o, m)
    return o

# ---------------- cassette (cm). Long axis = Y, head side = +X ----------------
W, L, T = 6.38, 10.0, 1.2
Z0, Z1 = -T / 2, T / 2
HUBS = [(0.0, 2.1), (0.0, -2.1)]

# two clear shell halves with a seam
for i, (zc, h) in enumerate(((Z1 - 0.3, 0.6), (Z0 + 0.3, 0.6))):
    box(f"Shell{i}", (W, L, h - 0.01), (0, 0, zc), M["clear"], bevel=0.16, seg=4, shell=0.09)
# raised perimeter rib and inner window frame on the top face
outer = box("Rib", (W - 0.5, L - 0.5, 0.05), (0, 0, Z1 + 0.02), M["clear"], bevel=0.02)
inner = box("Rib_c", (W - 0.7, L - 0.7, 0.3), (0, 0, Z1), M["clear"]); cut(outer, inner)
frame = box("Frame", (3.3, 7.9, 0.06), (-0.15, 0, Z1 + 0.025), M["clear"], bevel=0.025)
fc = box("Frame_c", (3.0, 7.6, 0.3), (-0.15, 0, Z1), M["clear"]); cut(frame, fc)
# smoked centre window with ribs, between the hubs
box("Window", (1.5, 2.3, 0.04), (0, 0, Z1 - 0.12), M["smoke"], bevel=0.01)
for k in range(9):
    box(f"WinRib{k}", (1.3, 0.03, 0.05), (0, -1.0 + k * 0.25, Z1 - 0.09), M["smoke"])
# trapezoid head area on the +X edge (raised clear plateau with a frosted rim)
trap = [(W / 2 - 0.02, -4.1), (W / 2 - 1.15, -3.3), (W / 2 - 1.15, 3.3), (W / 2 - 0.02, 4.1)]
prism("HeadPlateau", trap, Z1 - 0.02, Z1 + 0.06, M["clear"], bevel=0.04)
# capstan holes and guide holes with rims
for y in (-3.05, 3.05):
    ring(f"Capstan{y}", 0.26, 0.15, T + 0.02, (W / 2 - 0.55, y, 0), M["frost"], verts=48, bevel=0.02)
    cyl(f"CapHole{y}", 0.15, T, (W / 2 - 0.55, y, 0), M["smoke"], verts=32)
for y in (-1.45, 1.45):
    ring(f"Guide{y}", 0.22, 0.12, T + 0.02, (W / 2 - 0.4, y, 0), M["frost"], verts=48, bevel=0.02)
    cyl(f"GuidePin{y}", 0.11, T - 0.1, (W / 2 - 0.4, y, 0), M["brass"], verts=24)
# tape rollers near the corners of the head area
ROLLERS = [(W / 2 - 0.62, 3.75), (W / 2 - 0.62, -3.75)]
for x, y in ROLLERS:
    ring(f"Roller{y}", 0.3, 0.09, 0.42, (x, y, 0), M["white"], verts=48, bevel=0.02)
    cyl(f"RollerPin{y}", 0.09, T - 0.1, (x, y, 0), M["steel"], verts=24)
# pressure pad on a copper leaf spring, behind a steel shield
box("Spring", (0.05, 1.9, 0.38), (W / 2 - 0.38, 0, 0), M["copper"], bevel=0.01)
box("Felt", (0.18, 0.55, 0.32), (W / 2 - 0.22, 0, 0), M["felt"], bevel=0.02)
box("Shield", (0.06, 1.1, 0.5), (W / 2 - 0.55, 0, 0), M["steel"], bevel=0.015)
# shell openings along the head edge (dark slots seen through the plastic)
for y, h in ((-3.05, 0.5), (-1.45, 0.45), (0, 0.8), (1.45, 0.45), (3.05, 0.5)):
    box(f"Slot{y}", (0.12, h, 0.45), (W / 2 - 0.05, y, 0), M["smoke"], bevel=0.03)
# corner screws in clear bosses, plus the centre screw
for x, y in ((-2.75, 4.55), (2.75, 4.55), (-2.75, -4.55), (2.75, -4.55), (-1.35, 0.0)):
    ring(f"Boss{x}{y}", 0.38, 0.22, T, (x, y, 0), M["clear"], verts=64, bevel=0.03)
    cyl(f"Screw{x}{y}", 0.21, 0.08, (x, y, Z1 - 0.1), M["copper"], verts=48, bevel=0.03)
    for a in (0, math.pi / 2):
        box(f"Cross{x}{y}{a}", (0.26, 0.05, 0.03), (x, y, Z1 - 0.055), M["smoke"], rot=a)
    cyl(f"ScrewPost{x}{y}", 0.1, T - 0.2, (x, y, 0), M["copper"], verts=24)
# little orange slip clips on the long edges (like the reference)
for x, y in ((-W / 2 + 0.03, 3.2), (-W / 2 + 0.03, -3.2), (W / 2 - 0.03, 4.6), (W / 2 - 0.03, -4.6)):
    box(f"Clip{x}{y}", (0.1, 0.7, 0.5), (x, y, 0), M["orange"], bevel=0.04)
# label strip on the -X side (away from the head)
LAB = (-2.36, -1.23)
lab = box("Label", (LAB[1] - LAB[0], 8.6, 0.012), ((LAB[0] + LAB[1]) / 2, 0, Z1 + 0.01), M["label"], bevel=0.004)

# hubs (rendered alone so the app can spin and colour them)
hubs = []
for i, (x, y) in enumerate(HUBS):
    h = ring(f"Hub{i}", 0.86, 0.56, 0.9, (x, y, 0), M["white"], verts=96, bevel=0.03)
    hubs.append(h)
    for k in range(6):
        a = k * math.pi / 3
        t = box(f"Tooth{i}{k}", (0.32, 0.16, 0.8), (x + math.cos(a) * 0.52, y + math.sin(a) * 0.52, -0.03), M["white"], rot=a)
        hubs.append(t)
    cl = ring(f"HubClamp{i}", 0.62, 0.56, 0.92, (x, y, 0), M["white"], verts=96)
    hubs.append(cl)

# ---------------- lights / camera ----------------
world = bpy.data.worlds.new("w"); sc.world = world; world.use_nodes = True
world.node_tree.nodes["Background"].inputs[0].default_value = (0.005, 0.005, 0.006, 1)

def area(name, loc, rot, size, power, sy=None):
    bpy.ops.object.light_add(type="AREA", location=loc, rotation=rot)
    l = bpy.context.object; l.name = name
    l.data.shape = "RECTANGLE"; l.data.size = size; l.data.size_y = sy or size; l.data.energy = power
    return l

area("Key", (-14, 12, 30), (math.radians(-20), math.radians(-25), 0), 18, 14000)
area("Fill", (16, -10, 22), (math.radians(25), math.radians(30), 0), 20, 5000)
area("Streak", (-1.0, 1.0, 40), (0, 0, math.radians(32)), 0.8, 160, sy=60)
area("Streak2", (2.2, -1.0, 40), (0, 0, math.radians(32)), 0.3, 80, sy=60)
area("RimL", (-30, 0, 3), (0, math.radians(-82), 0), 14, 4000)
area("RimR", (30, 0, 3), (0, math.radians(82), 0), 14, 4000)
area("RimT", (0, 30, 3), (math.radians(82), 0, 0), 14, 2500)

bpy.ops.object.camera_add(location=(0, 0, 50)); cam = bpy.context.object; sc.camera = cam
VIS_W = 6.62
cam.data.type = "ORTHO"; cam.data.ortho_scale = VIS_W * 1920 / 1080
PXCM = 1080 / VIS_W

r = sc.render; r.engine = "CYCLES"
r.resolution_x, r.resolution_y, r.resolution_percentage = 1080, 1920, PCT
r.film_transparent = True
r.image_settings.file_format = "PNG"; r.image_settings.color_mode = "RGBA"
cy = sc.cycles; cy.samples = SAMPLES; cy.use_denoising = True
for attr, val in (("film_transparent_glass", True), ("film_transparent_roughness", 0.2)):
    for holder in (cy, r):
        if hasattr(holder, attr): setattr(holder, attr, val)
cy.max_bounces = 16; cy.transmission_bounces = 16; cy.glossy_bounces = 8
try:
    sc.view_settings.view_transform = "AgX"; sc.view_settings.look = "AgX - Medium High Contrast"
except Exception:
    pass

visible = [o for o in sc.objects if o.type == "MESH" and not o.hide_render]
def only(objs):
    for o in visible: o.hide_render = o not in objs
def render(name):
    r.filepath = os.path.join(OUT, name); bpy.ops.render.render(write_still=True); print("WROTE", r.filepath)

def px(v):
    c = world_to_camera_view(sc, cam, Vector(v))
    return [round(c.x * 1080, 1), round((1 - c.y) * 1920, 1)]
meta = {
    "size": [1080, 1920], "pxcm": round(PXCM, 3),
    "hubs": [px((x, y, 0)) for x, y in HUBS],
    "hub_crop_px": round(1.0 * PXCM),
    "pack_min_r": round(0.9 * PXCM, 1), "pack_max_r": round(2.02 * PXCM, 1),
    "rollers": [px((x - 0.3, y, 0)) for x, y in ROLLERS],
    "head_line_x": px((W / 2 - 0.24, 0, 0))[0],
    "strip_head": [px((LAB[0], 4.15, Z1)), px((LAB[1], -4.15, Z1))],
    "label_rect": [px((LAB[0], 4.3, Z1)), px((LAB[1], -4.3, Z1))],
}
json.dump(meta, open(os.path.join(OUT, "meta.json"), "w"), indent=1)

hub_set = set(hubs)
if "base" in PASSES:
    only([o for o in visible if o not in hub_set]); render("base.png")
if "hubs" in PASSES:
    only(list(hub_set)); render("hubs.png")
if "label" in PASSES:
    em = bpy.data.materials.new("em"); em.use_nodes = True; nt = em.node_tree; nt.nodes.clear()
    e = nt.nodes.new("ShaderNodeEmission"); oo = nt.nodes.new("ShaderNodeOutputMaterial")
    nt.links.new(e.outputs[0], oo.inputs[0])
    cy.samples = 4; cy.use_denoising = False; sc.view_settings.view_transform = "Standard"
    setmat(lab, em); only([lab]); render("labelmask.png")
print("META", json.dumps(meta))

# ---------------- hero: angled 3D icon for the settings screen ----------------
if "hero" in PASSES:
    for o in visible: o.hide_render = False
    tape = mat("heroTape", (0.12, 0.9, 0.03), rough=0.35)
    for i, (x, y) in enumerate(HUBS):
        cyl(f"HeroPack{i}", 1.55 if i == 0 else 1.25, 0.36, (x, y, 0), tape, verts=128)
    setmat(lab, mat("heroLabel", (1.0, 0.82, 0.08), rough=0.6))
    bpy.ops.object.camera_add(location=(6.5, -17, 15)); hc = bpy.context.object
    hc.data.lens = 46
    tgt = bpy.data.objects.new("tgt", None); sc.collection.objects.link(tgt); tgt.location = (0, 0, 0)
    tc = hc.constraints.new("TRACK_TO"); tc.target = tgt; tc.track_axis = "TRACK_NEGATIVE_Z"; tc.up_axis = "UP_Y"
    sc.camera = hc
    bpy.ops.mesh.primitive_plane_add(size=80, location=(0, 0, Z0 - 0.01)); pl = bpy.context.object
    pl.is_shadow_catcher = True
    r.resolution_x, r.resolution_y, r.resolution_percentage = 1600, 2000, 100
    render("hero.png")
