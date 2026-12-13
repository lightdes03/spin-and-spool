"""Portrait direct-drive style turntable (mustard / black / gold), rendered as layers for the lock screen.
Run: blender -b --factory-startup -P turntable_scene.py -- <outdir> <res_percent> <samples> [passes]
Passes: base (deck, record, arm base; no moving arm, no spindle), arm (moving tonearm at rest), spindle.
Units: cm. Camera looks straight down; screen is 1080 x 1920.
"""
import bpy, json, math, os, sys
from mathutils import Vector
from bpy_extras.object_utils import world_to_camera_view

argv = sys.argv[sys.argv.index("--") + 1:]
OUT = os.path.abspath(argv[0]); PCT = int(argv[1]); SAMPLES = int(argv[2])
PASSES = argv[3].split(",") if len(argv) > 3 else ["base", "arm", "spindle"]
os.makedirs(OUT, exist_ok=True)
sc = bpy.context.scene
for o in list(bpy.data.objects):
    bpy.data.objects.remove(o, do_unlink=True)

def mat(name, color, metal=0.0, rough=0.4, coat=0.0, aniso=0.0, emit=None):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*color, 1)
    b.inputs["Metallic"].default_value = metal
    b.inputs["Roughness"].default_value = rough
    b.inputs["Coat Weight"].default_value = coat
    if aniso:
        b.inputs["Anisotropic"].default_value = aniso
    if emit:
        b.inputs["Emission Color"].default_value = (*emit, 1); b.inputs["Emission Strength"].default_value = 2.0
    return m

def powder(m):
    nt = m.node_tree; N = nt.nodes
    n = N.new("ShaderNodeTexNoise"); n.inputs["Scale"].default_value = 900.0; n.inputs["Detail"].default_value = 4.0
    bp = N.new("ShaderNodeBump"); bp.inputs["Strength"].default_value = 0.06
    nt.links.new(n.outputs["Fac"], bp.inputs["Height"]); nt.links.new(bp.outputs[0], N["Principled BSDF"].inputs["Normal"])
    return m

M = dict(
    paint=powder(mat("paint", (0.6, 0.34, 0.012), rough=0.45, coat=0.25)),
    black=mat("black", (0.015, 0.015, 0.016), rough=0.35, coat=0.3),
    rubber=mat("rubber", (0.02, 0.02, 0.02), rough=0.8),
    alu=mat("alu", (0.82, 0.82, 0.84), metal=1.0, rough=0.25, aniso=0.6),
    chrome=mat("chrome", (0.9, 0.9, 0.92), metal=1.0, rough=0.08),
    gold=mat("gold", (1.0, 0.74, 0.36), metal=1.0, rough=0.16),
    red=mat("red", (0.5, 0.02, 0.02), rough=0.3),
    white=mat("white", (0.9, 0.9, 0.88), rough=0.4),
    darkgrey=mat("darkgrey", (0.06, 0.06, 0.065), rough=0.5),
)

def setmat(o, m):
    o.data.materials.clear(); o.data.materials.append(m)

def smooth(o):
    for p in o.data.polygons: p.use_smooth = True

def box(name, size, loc, m, bevel=0.0, seg=3, rotz=0.0):
    bpy.ops.mesh.primitive_cube_add(size=1, location=loc)
    o = bpy.context.object; o.name = name; o.scale = size
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    o.rotation_euler[2] = rotz
    if bevel:
        md = o.modifiers.new("bev", "BEVEL"); md.width = bevel; md.segments = seg; smooth(o)
    setmat(o, m); return o

def cyl(name, r, h, loc, m, verts=96, bevel=0.0, rot=(0, 0, 0)):
    bpy.ops.mesh.primitive_cylinder_add(radius=r, depth=h, location=loc, vertices=verts, rotation=rot)
    o = bpy.context.object; o.name = name
    if bevel:
        md = o.modifiers.new("bev", "BEVEL"); md.width = bevel; md.segments = 3; md.limit_method = "ANGLE"
    smooth(o); setmat(o, m); return o

def cut(o, c):
    md = o.modifiers.new("b", "BOOLEAN"); md.object = c; md.operation = "DIFFERENCE"
    c.hide_render = True; c.hide_viewport = True

# ---------------- grille shader (black perforated metal) ----------------
def grille_mat():
    m = bpy.data.materials.new("grille"); m.use_nodes = True
    nt = m.node_tree; N = nt.nodes; Lk = nt.links
    b = N["Principled BSDF"]
    tc = N.new("ShaderNodeTexCoord"); mp = N.new("ShaderNodeMapping")
    mp.inputs["Scale"].default_value = (2.2, 2.2, 1)                 # holes per cm
    Lk.new(tc.outputs["Object"], mp.inputs["Vector"])
    sep = N.new("ShaderNodeSeparateXYZ"); Lk.new(mp.outputs[0], sep.inputs[0])
    fx = N.new("ShaderNodeMath"); fx.operation = "FRACT"; Lk.new(sep.outputs[0], fx.inputs[0])
    fy = N.new("ShaderNodeMath"); fy.operation = "FRACT"; Lk.new(sep.outputs[1], fy.inputs[0])
    comb = N.new("ShaderNodeCombineXYZ"); Lk.new(fx.outputs[0], comb.inputs[0]); Lk.new(fy.outputs[0], comb.inputs[1])
    sub = N.new("ShaderNodeVectorMath"); sub.operation = "SUBTRACT"; sub.inputs[1].default_value = (0.5, 0.5, 0)
    Lk.new(comb.outputs[0], sub.inputs[0])
    ln = N.new("ShaderNodeVectorMath"); ln.operation = "LENGTH"; Lk.new(sub.outputs[0], ln.inputs[0])
    ramp = N.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].position = 0.3; ramp.color_ramp.elements[0].color = (0, 0, 0, 1)
    ramp.color_ramp.elements[1].position = 0.34; ramp.color_ramp.elements[1].color = (1, 1, 1, 1)
    Lk.new(ln.outputs["Value"], ramp.inputs[0])
    mix = N.new("ShaderNodeMix"); mix.data_type = "RGBA"
    mix.inputs["A"].default_value = (0.0, 0.0, 0.0, 1); mix.inputs["B"].default_value = (0.035, 0.035, 0.038, 1)
    Lk.new(ramp.outputs[0], mix.inputs["Factor"]); Lk.new(mix.outputs["Result"], b.inputs["Base Color"])
    rr = N.new("ShaderNodeMapRange"); rr.inputs["To Min"].default_value = 0.9; rr.inputs["To Max"].default_value = 0.32
    Lk.new(ramp.outputs[0], rr.inputs["Value"]); Lk.new(rr.outputs[0], b.inputs["Roughness"])
    b.inputs["Metallic"].default_value = 0.6
    bump = N.new("ShaderNodeBump"); bump.inputs["Strength"].default_value = 0.6
    Lk.new(ramp.outputs[0], bump.inputs["Height"]); Lk.new(bump.outputs[0], b.inputs["Normal"])
    return m

# ---------------- record shader (black vinyl with grooves, radial sheen) ----------------
def vinyl_mat():
    m = bpy.data.materials.new("vinyl"); m.use_nodes = True
    nt = m.node_tree; N = nt.nodes; Lk = nt.links
    b = N["Principled BSDF"]
    b.inputs["Base Color"].default_value = (0.008, 0.008, 0.009, 1)
    b.inputs["Roughness"].default_value = 0.13
    b.inputs["Anisotropic"].default_value = 0.92
    dust = N.new("ShaderNodeTexNoise"); dust.inputs["Scale"].default_value = 260.0; dust.inputs["Detail"].default_value = 2.0
    dr = N.new("ShaderNodeValToRGB"); dr.color_ramp.elements[0].position = 0.74; dr.color_ramp.elements[1].position = 0.78
    nt.links.new(dust.outputs["Fac"], dr.inputs[0])
    dm = N.new("ShaderNodeMix"); dm.data_type = "RGBA"
    dm.inputs["A"].default_value = (0.008, 0.008, 0.009, 1); dm.inputs["B"].default_value = (0.35, 0.35, 0.35, 1)
    dmul = N.new("ShaderNodeMath"); dmul.operation = "MULTIPLY"; dmul.inputs[1].default_value = 0.35
    nt.links.new(dr.outputs[0], dmul.inputs[0]); nt.links.new(dmul.outputs[0], dm.inputs["Factor"])
    nt.links.new(dm.outputs["Result"], b.inputs["Base Color"])
    b.inputs["Coat Weight"].default_value = 0.15
    tg = N.new("ShaderNodeTangent"); tg.direction_type = "RADIAL"; tg.axis = "Z"
    Lk.new(tg.outputs[0], b.inputs["Tangent"])
    tc = N.new("ShaderNodeTexCoord")
    ln = N.new("ShaderNodeVectorMath"); ln.operation = "LENGTH"; Lk.new(tc.outputs["Object"], ln.inputs[0])
    mul = N.new("ShaderNodeMath"); mul.operation = "MULTIPLY"; mul.inputs[1].default_value = 45.0
    Lk.new(ln.outputs["Value"], mul.inputs[0])
    sn = N.new("ShaderNodeMath"); sn.operation = "SINE"; Lk.new(mul.outputs[0], sn.inputs[0])
    # grooves only in the played area, with a few quiet gaps between tracks
    ramp = N.new("ShaderNodeValToRGB"); cr = ramp.color_ramp
    cr.interpolation = "CONSTANT"
    stops = [(0.0, 0), (6.3, 1), (7.8, 0.15), (7.9, 1), (9.5, 0.15), (9.6, 1), (11.2, 0.15), (11.3, 1), (12.75, 0.25), (13.0, 0)]
    cr.elements[0].position = 0.0; cr.elements[0].color = (0, 0, 0, 1)
    cr.elements[1].position = stops[1][0] / 15.0; cr.elements[1].color = (1, 1, 1, 1)
    for pos, v in stops[2:]:
        e = cr.elements.new(pos / 15.0); e.color = (v, v, v, 1)
    sc15 = N.new("ShaderNodeMath"); sc15.operation = "DIVIDE"; sc15.inputs[1].default_value = 15.0
    Lk.new(ln.outputs["Value"], sc15.inputs[0]); Lk.new(sc15.outputs[0], ramp.inputs[0])
    h = N.new("ShaderNodeMath"); h.operation = "MULTIPLY"
    Lk.new(sn.outputs[0], h.inputs[0]); Lk.new(ramp.outputs[0], h.inputs[1])
    bump = N.new("ShaderNodeBump"); bump.inputs["Strength"].default_value = 0.3; bump.inputs["Distance"].default_value = 0.004
    Lk.new(h.outputs[0], bump.inputs["Height"]); Lk.new(bump.outputs[0], b.inputs["Normal"])
    return m

# ---------------- model ----------------
Z = 0.0                                  # deck top surface
C = (-3.0, -16.9)                        # platter centre
PIVOT = (14.6, -4.9)

body = box("Body", (40.0, 70.0, 4.0), (0, 0, Z - 2.0), M["paint"], bevel=0.6, seg=6)
# top speaker panel: yellow frame with a recessed black grille
recess = box("Recess", (44.0, 36.0, 1.2), (0, 18.9, Z), M["paint"])
cut(body, recess)
gr = box("Grille", (44.0, 36.0, 0.2), (0, 18.9, Z - 0.6), grille_mat())
box("Divider", (40.0, 0.35, 0.08), (0, 0.35, Z + 0.02), M["black"], bevel=0.02)
# platter: aluminium rim with strobe dots, black top, record
cyl("PlatterRim", 13.6, 1.2, (C[0], C[1], Z + 0.4), M["alu"], verts=256, bevel=0.15)
cyl("PlatterTop", 13.25, 0.12, (C[0], C[1], Z + 1.03), M["rubber"], verts=256)
for row, rr in enumerate((14.72, 14.48, 14.24, 14.0)[:2]):
    pass
# strobe dots on the rim: one dot arrayed around the centre
def dot_ring(name, rr, z, count, size):
    bpy.ops.mesh.primitive_cylinder_add(radius=size, depth=0.08, vertices=12, location=(0, 0, 0))
    d = bpy.context.object; d.name = name
    for v in d.data.vertices: v.co.x += rr
    d.location = (C[0], C[1], z)
    setmat(d, M["chrome"])
    bpy.ops.object.empty_add(location=(C[0], C[1], z)); e = bpy.context.object
    e.rotation_euler[2] = 2 * math.pi / count
    a = d.modifiers.new("arr", "ARRAY"); a.count = count; a.use_relative_offset = False
    a.use_object_offset = True; a.offset_object = e
    return d
for k, rr in enumerate((13.47, 13.25, 13.03)):
    dot_ring(f"Strobe{k}", rr, Z + 1.0, 170, 0.07)
rec = cyl("Record", 13.15, 0.18, (C[0], C[1], Z + 1.18), vinyl_mat(), verts=256, bevel=0.04)
cyl("LabelBed", 4.6, 0.19, (C[0], C[1], Z + 1.18), M["darkgrey"], verts=128)
spindle = [cyl("Spindle", 0.36, 1.6, (C[0], C[1], Z + 1.6), M["chrome"], verts=48, bevel=0.1)]

# tonearm base (static) and arm rest
cyl("ArmBase", 3.4, 0.5, (PIVOT[0], PIVOT[1], Z + 0.25), M["black"], verts=128, bevel=0.15)
cyl("ArmBaseRing", 2.3, 0.7, (PIVOT[0], PIVOT[1], Z + 0.55), M["alu"], verts=128, bevel=0.08)
cyl("AntiSkate", 0.8, 0.6, (PIVOT[0] - 2.6, PIVOT[1] + 2.1, Z + 0.5), M["black"], verts=48, bevel=0.1)
REST = (PIVOT[0] + 0.2, PIVOT[1] - 18.6)
cyl("RestPost", 0.45, 2.2, (REST[0], REST[1], Z + 1.0), M["black"], verts=32, bevel=0.1)
box("RestClip", (1.2, 0.5, 0.4), (REST[0], REST[1], Z + 2.1), M["black"], bevel=0.1)
box("LiftLever", (0.5, 2.4, 0.5), (PIVOT[0] + 2.6, PIVOT[1] - 4.5, Z + 0.4), M["black"], bevel=0.15)

# moving tonearm, pointing toward -Y from the pivot (rest position)
arm = []
arm.append(cyl("Gimbal", 1.5, 2.6, (PIVOT[0], PIVOT[1], Z + 1.9), M["black"], verts=64, bevel=0.2))
arm.append(cyl("GimbalCap", 1.05, 0.5, (PIVOT[0], PIVOT[1], Z + 3.3), M["gold"], verts=64, bevel=0.1))
arm.append(cyl("Counterweight", 1.35, 3.0, (PIVOT[0], PIVOT[1] + 4.2, Z + 2.6), M["black"], verts=64, bevel=0.15, rot=(math.pi / 2, 0, 0)))
arm.append(cyl("CWRing", 1.4, 0.35, (PIVOT[0], PIVOT[1] + 3.0, Z + 2.6), M["alu"], verts=64, rot=(math.pi / 2, 0, 0)))
arm.append(cyl("Stub", 0.32, 4.0, (PIVOT[0], PIVOT[1] + 2.0, Z + 2.6), M["gold"], verts=32, rot=(math.pi / 2, 0, 0)))
# S-shaped gold tube built from a bezier curve
cu = bpy.data.curves.new("ArmTube", "CURVE"); cu.dimensions = "3D"; cu.bevel_depth = 0.33; cu.bevel_resolution = 6
sp = cu.splines.new("BEZIER"); sp.bezier_points.add(3)
pts = [(PIVOT[0], PIVOT[1], Z + 2.6), (PIVOT[0] - 0.6, PIVOT[1] - 7.0, Z + 2.5),
       (PIVOT[0] + 0.6, PIVOT[1] - 13.5, Z + 2.4), (PIVOT[0] - 0.9, PIVOT[1] - 17.8, Z + 2.3)]
for bp, p in zip(sp.bezier_points, pts):
    bp.co = p; bp.handle_left_type = bp.handle_right_type = "AUTO"
tube = bpy.data.objects.new("ArmTube", cu); sc.collection.objects.link(tube); tube.data.materials.append(M["gold"])
arm.append(tube)
arm.append(box("ArmCollar", (0.85, 0.9, 0.85), (PIVOT[0] - 0.9, PIVOT[1] - 17.9, Z + 2.3), M["black"], bevel=0.15))
# headshell (angled) + cartridge + finger lift
HS = (PIVOT[0] - 1.55, PIVOT[1] - 19.4)
hs = box("Headshell", (1.7, 3.1, 0.35), (HS[0], HS[1], Z + 2.15), M["black"], bevel=0.12, rotz=math.radians(-22))
arm.append(hs)
arm.append(box("Cartridge", (1.25, 1.9, 0.9), (HS[0] - 0.25, HS[1] - 0.55, Z + 1.65), M["gold"], bevel=0.1, rotz=math.radians(-22)))
arm.append(box("CartTop", (1.27, 1.2, 0.2), (HS[0] - 0.12, HS[1] - 0.2, Z + 2.15), M["red"], bevel=0.05, rotz=math.radians(-22)))
fl = box("FingerLift", (0.25, 1.6, 0.2), (HS[0] + 1.25, HS[1] - 0.2, Z + 2.3), M["chrome"], bevel=0.08, rotz=math.radians(-60))
arm.append(fl)
STYLUS = (HS[0] - 0.75, HS[1] - 1.45)

# controls: start/stop, 33/45, pitch slider, power dial, strobe light
box("StartStop", (3.8, 2.6, 0.35), (-14.9, -31.9, Z + 0.17), M["black"], bevel=0.18)
box("StartStopEdge", (3.6, 0.12, 0.05), (-14.9, -32.9, Z + 0.37), M["darkgrey"])
for i, x in enumerate((-10.9, -8.9)):
    box(f"Speed{i}", (1.6, 0.75, 0.3), (x, -32.6, Z + 0.15), M["black"], bevel=0.12)
cyl("PowerDial", 1.4, 0.9, (-15.4, -2.6, Z + 0.45), M["black"], verts=64, bevel=0.2)
box("PowerMark", (0.15, 0.9, 0.05), (-15.4, -2.1, Z + 0.92), M["white"])
slot = box("PitchSlot", (0.5, 9.0, 0.1), (17.2, -26.6, Z + 0.02), M["black"], bevel=0.1)
box("PitchPlate", (2.2, 10.2, 0.12), (17.2, -26.6, Z + 0.0), M["darkgrey"], bevel=0.2)
box("PitchKnob", (1.8, 1.0, 0.9), (17.2, -26.2, Z + 0.45), M["black"], bevel=0.25)
for k in range(9):
    box(f"Tick{k}", (0.45 if k != 4 else 0.8, 0.06, 0.03), (15.75, -30.6 + k, Z + 0.07), M["white"])
LED = (-16.3, -28.2)
cyl("StrobeLight", 0.9, 1.0, (LED[0], LED[1], Z + 0.5), M["black"], verts=48, bevel=0.2)
cyl("StrobeLens", 0.45, 1.05, (LED[0], LED[1], Z + 0.55), M["red"], verts=32, bevel=0.1)
cyl("TargetLight", 0.7, 0.6, (11.2, -32.2, Z + 0.3), M["alu"], verts=48, bevel=0.1)
for x, y in ((-18.6, -33.4), (18.6, -33.4)):
    cyl("Foot", 0.5, 0.2, (x, y, Z + 0.05), M["chrome"], verts=32)

# ---------------- lights / camera ----------------
world = bpy.data.worlds.new("w"); sc.world = world; world.use_nodes = True
world.node_tree.nodes["Background"].inputs[0].default_value = (0.05, 0.05, 0.05, 1)

def area(name, loc, rot, size, power, sy=None):
    bpy.ops.object.light_add(type="AREA", location=loc, rotation=rot)
    l = bpy.context.object; l.name = name; l.data.shape = "RECTANGLE"
    l.data.size = size; l.data.size_y = sy or size; l.data.energy = power
    return l

area("Key", (-45, 40, 90), (math.radians(-22), math.radians(-25), 0), 60, 120000)
area("Fill", (50, -35, 70), (math.radians(25), math.radians(32), 0), 70, 40000)
area("Top", (C[0], C[1], 120), (0, 0, math.radians(38)), 2.5, 6500, sy=34)       # sheen across the record
area("Rim", (0, -90, 25), (math.radians(-75), 0, 0), 60, 18000)

bpy.ops.object.camera_add(location=(0, 0, 200)); cam = bpy.context.object; sc.camera = cam
VIS_W = 38.0
cam.data.type = "ORTHO"; cam.data.ortho_scale = VIS_W * 1920 / 1080; cam.data.clip_end = 500
PXCM = 1080 / VIS_W

r = sc.render; r.engine = "CYCLES"
r.resolution_x, r.resolution_y, r.resolution_percentage = 1080, 1920, PCT
r.image_settings.file_format = "PNG"; r.image_settings.color_mode = "RGBA"
cy = sc.cycles; cy.samples = SAMPLES; cy.use_denoising = True
r.use_border = False
try:
    sc.view_settings.view_transform = "AgX"; sc.view_settings.look = "AgX - Medium High Contrast"
except Exception:
    pass

visible = [o for o in sc.objects if o.type in ("MESH", "CURVE") and not o.hide_render]
def only(objs, shadow_from=()):
    for o in visible:
        o.hide_render = o not in objs
def render(name, transparent):
    r.film_transparent = transparent
    r.filepath = os.path.join(OUT, name); bpy.ops.render.render(write_still=True); print("WROTE", r.filepath)

def px(v):
    c = world_to_camera_view(sc, cam, Vector(v))
    return [round(c.x * 1080, 1), round((1 - c.y) * 1920, 1)]
meta = {
    "size": [1080, 1920], "pxcm": round(PXCM, 3),
    "center": px((C[0], C[1], Z)), "label_r": round(4.55 * PXCM, 1),
    "groove_out": round(12.8 * PXCM, 1), "groove_in": round(6.3 * PXCM, 1),
    "pivot": px((PIVOT[0], PIVOT[1], Z)), "stylus_rest": px((STYLUS[0], STYLUS[1], Z)),
    "led": px((LED[0], LED[1], Z)),
}
json.dump(meta, open(os.path.join(OUT, "meta.json"), "w"), indent=1)

arm_set = set(arm)
if "base" in PASSES:
    only([o for o in visible if o not in arm_set and o not in spindle]); render("base.png", False)
if "arm" in PASSES:
    only(arm); render("arm.png", True)
if "spindle" in PASSES:
    only(spindle); render("spindle.png", True)
print("META", json.dumps(meta))

# ---------------- hero: angled 3D icon of the whole deck for the settings screen ----------------
if "hero" in PASSES:
    for o in visible: o.hide_render = False
    for n in ("Recess", "Grille"):            # keep the grille inside the body for the floating model
        o = bpy.data.objects.get(n)
        if o: o.scale.x = 38.4 / 44.0; o.scale.y = 34.6 / 36.0; o.location.y = 16.8
    lab_m = mat("heroLabel", (0.75, 0.05, 0.03), rough=0.5)
    cyl("HeroLabel", 4.5, 0.03, (C[0], C[1], Z + 1.28), lab_m, verts=128)
    bpy.ops.object.camera_add(location=(34, -92, 78)); hc = bpy.context.object
    hc.data.lens = 46
    tgt = bpy.data.objects.new("tgt", None); sc.collection.objects.link(tgt); tgt.location = (0, -1.5, 0)
    tc = hc.constraints.new("TRACK_TO"); tc.target = tgt; tc.track_axis = "TRACK_NEGATIVE_Z"; tc.up_axis = "UP_Y"
    sc.camera = hc
    bpy.ops.mesh.primitive_plane_add(size=400, location=(0, 0, -4.05)); pl = bpy.context.object
    pl.is_shadow_catcher = True
    r.resolution_x, r.resolution_y, r.resolution_percentage = 1600, 2000, 100
    render("hero.png", True)
