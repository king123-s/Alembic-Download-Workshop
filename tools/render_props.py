# -*- coding: utf-8 -*-
"""
Quaternius Fantasy Props MegaKit -> 统一规格的透明底 2D 图标批量渲染脚本

特点：
1. 自动解决 glTF 贴图路径问题：模型在 Exports/glTF，贴图在 Textures，
   通过硬链接建立临时 staging 目录，不修改原始素材包，导入后不会变成白模。
2. 统一正交相机、3/4 俯视角、左上 45° 平光、Standard 色彩管理，
   保证 94 个模型渲染出来的比例、光影、色调完全一致。
3. 输出 RGBA 透明 PNG，可直接进 Android res/drawable 或再统一压色板。

运行示例（Blender 后台模式）：
  blender -b --python render_props.py -- --only Cauldron,Potion_1,Potion_2,Potion_4
  blender -b --python render_props.py -- --size 512
  blender -b --python render_props.py -- --engine CYCLES --size 1024

所有路径都可用命令行参数覆盖，默认指向本机 Downloads 中的素材包。
"""

import argparse
import json
import math
import os
import shutil
import sys
import traceback

import bpy
from mathutils import Vector

DEFAULT_ROOT = "C:/Users/Fiona zhang/Downloads/Fantasy Props MegaKit[Standard]"
DEFAULT_GLTF_DIR = DEFAULT_ROOT + "/Exports/glTF"
DEFAULT_TEXTURES_DIR = DEFAULT_ROOT + "/Textures"
DEFAULT_OUTPUT_DIR = "C:/Users/Fiona zhang/Desktop/kotlin/down/tools/rendered_icons"


def parse_args():
    argv = sys.argv
    if "--" in argv:
        argv = argv[argv.index("--") + 1:]
    else:
        argv = []

    p = argparse.ArgumentParser(description="Batch render glTF props to flat 2D icons")
    p.add_argument("--gltf-dir", default=DEFAULT_GLTF_DIR)
    p.add_argument("--textures-dir", default=DEFAULT_TEXTURES_DIR)
    p.add_argument("--output", default=DEFAULT_OUTPUT_DIR)
    p.add_argument("--staging", default="", help="临时工作目录，默认在 output/_staging")
    p.add_argument("--size", type=int, default=512, help="输出边长（正方形）")
    p.add_argument("--azimuth", type=float, default=35.0, help="相机水平角（度）")
    p.add_argument("--elevation", type=float, default=25.0, help="相机俯仰角（度）")
    p.add_argument("--margin", type=float, default=1.45, help="留白系数，越大图标越小")
    p.add_argument("--flat", action="store_true", help="纯均匀环境光，完全无方向阴影")
    p.add_argument("--engine", choices=["AUTO", "EEVEE", "CYCLES"], default="AUTO")
    p.add_argument("--only", default="", help="逗号分隔的模型名白名单，支持子串匹配")
    p.add_argument("--limit", type=int, default=0, help="最多渲染多少个，0 表示全部")
    p.add_argument("--overwrite", action="store_true", help="覆盖已存在的 PNG")
    return p.parse_args(argv)


def link_or_copy(src, dst):
    """优先硬链接（同盘零开销），失败则复制；不修改源文件。"""
    if os.path.exists(dst):
        return
    try:
        os.link(src, dst)
    except OSError:
        shutil.copy2(src, dst)


def prepare_staging(gltf_dir, textures_dir, staging_dir):
    """把贴图硬链接到 staging，使 glTF 的相对 uri 能被正确解析。"""
    os.makedirs(staging_dir, exist_ok=True)
    if not os.path.isdir(textures_dir):
        print("[staging] 警告：未找到贴图目录 %s，模型可能渲染为白模" % textures_dir)
    linked = 0
    for fname in os.listdir(textures_dir):
        if fname.lower().endswith(".png"):
            link_or_copy(os.path.join(textures_dir, fname), os.path.join(staging_dir, fname))
            linked += 1
    print("[staging] 贴图已就绪: %d 个 -> %s" % (linked, staging_dir))
    return staging_dir


def stage_model(name, gltf_dir, staging_dir):
    """把单个 gltf 及其 bin 缓冲链接到 staging，返回可导入的路径。"""
    src_gltf = os.path.join(gltf_dir, name + ".gltf")
    dst_gltf = os.path.join(staging_dir, name + ".gltf")
    link_or_copy(src_gltf, dst_gltf)

    # 按 glTF 规范解析 buffers 中引用的 .bin 文件
    with open(src_gltf, "r", encoding="utf-8") as f:
        doc = json.load(f)
    for buf in doc.get("buffers", []):
        uri = buf.get("uri", "")
        if uri and not uri.startswith("data:"):
            bin_name = os.path.basename(uri)
            src_bin = os.path.join(gltf_dir, bin_name)
            if os.path.exists(src_bin):
                link_or_copy(src_bin, os.path.join(staging_dir, bin_name))
    return dst_gltf


def reset_scene():
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete(use_global=False)
    for datablocks in (bpy.data.meshes, bpy.data.materials, bpy.data.images,
                       bpy.data.cameras, bpy.data.lights):
        for block in list(datablocks):
            if block.users == 0:
                datablocks.remove(block)


def import_gltf(path):
    bpy.ops.import_scene.gltf(filepath=path)
    bpy.context.view_layer.update()


def fit_model_to_unit():
    """计算模型世界包围盒，缩放归一到最大边 1.0 并把中心移到原点。"""
    meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
    if not meshes:
        raise RuntimeError("场景中没有 MESH 对象")

    corners = []
    for obj in meshes:
        for c in obj.bound_box:
            corners.append(obj.matrix_world @ Vector(c))
    if not corners:
        raise RuntimeError("无法计算包围盒")

    min_v = Vector((min(v.x for v in corners), min(v.y for v in corners), min(v.z for v in corners)))
    max_v = Vector((max(v.x for v in corners), max(v.y for v in corners), max(v.z for v in corners)))
    center = (min_v + max_v) * 0.5
    size = max_v - min_v
    max_dim = max(size.x, size.y, size.z)
    if max_dim <= 1e-6:
        raise RuntimeError("模型尺寸异常")

    scale = 1.0 / max_dim
    rig = bpy.data.objects.new("IconRig", None)
    bpy.context.collection.objects.link(rig)
    roots = [o for o in bpy.context.scene.objects if o.parent is None and o != rig]
    for o in roots:
        o.parent = rig
    rig.scale = (scale, scale, scale)
    rig.location = -center * scale
    bpy.context.view_layer.update()
    return rig


def look_at(obj, target):
    direction = Vector(target) - obj.location
    obj.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()


def setup_camera(args):
    cam_data = bpy.data.cameras.new("OrthoCam")
    cam_data.type = "ORTHO"
    cam_data.ortho_scale = args.margin
    cam = bpy.data.objects.new("OrthoCam", cam_data)
    bpy.context.collection.objects.link(cam)
    bpy.context.scene.camera = cam

    a = math.radians(args.azimuth)
    e = math.radians(args.elevation)
    dist = 5.0
    cam.location = (
        dist * math.cos(e) * math.sin(a),
        -dist * math.cos(e) * math.cos(a),
        dist * math.sin(e),
    )
    look_at(cam, (0.0, 0.0, 0.0))
    return cam


def setup_lighting(flat=False):
    scene = bpy.context.scene
    world = bpy.data.worlds.new("FlatWorld")
    world.use_nodes = True
    bg = world.node_tree.nodes.get("Background")
    if bg:
        bg.inputs["Color"].default_value = (1.0, 1.0, 1.0, 1.0)
        bg.inputs["Strength"].default_value = 1.15 if flat else 0.85
    scene.world = world

    if not flat:
        # 主光来自左上 45°，对应 Alembic 原型的光源设定
        sun_data = bpy.data.lights.new("KeySun", type="SUN")
        sun_data.energy = 1.1
        sun_data.angle = 0.6  # 软化边缘，避免硬阴影
        sun = bpy.data.objects.new("KeySun", sun_data)
        bpy.context.collection.objects.link(sun)
        sun.location = (-3.0, -3.0, 5.0)
        look_at(sun, (0.0, 0.0, 0.0))

        fill_data = bpy.data.lights.new("FillSun", type="SUN")
        fill_data.energy = 0.25
        fill_data.angle = 0.9
        fill = bpy.data.objects.new("FillSun", fill_data)
        bpy.context.collection.objects.link(fill)
        fill.location = (4.0, 3.0, 2.0)
        look_at(fill, (0.0, 0.0, 0.0))


def setup_render(args):
    scene = bpy.context.scene
    if args.engine == "CYCLES":
        scene.render.engine = "CYCLES"
        scene.cycles.samples = 32
        scene.cycles.use_denoising = True
    else:
        # 4.2+ 的 Eevee 标识为 BLENDER_EEVEE_NEXT，旧版为 BLENDER_EEVEE
        for engine_id in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE"):
            try:
                scene.render.engine = engine_id
                break
            except (TypeError, ValueError):
                continue
        try:
            scene.eevee.taa_render_samples = 32
        except AttributeError:
            pass
        try:
            scene.eevee.taa_samples = 16
        except AttributeError:
            pass

    scene.render.resolution_x = args.size
    scene.render.resolution_y = args.size
    scene.render.resolution_percentage = 100
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.render.image_settings.color_depth = "8"
    scene.render.image_settings.compression = 15

    # Standard 而非 AgX/Filmic，保持原始贴图色相，便于后续统一压色板
    try:
        scene.view_settings.view_transform = "Standard"
        scene.view_settings.look = "None"
    except (TypeError, ValueError):
        pass
    scene.view_settings.exposure = 0.0
    scene.view_settings.gamma = 1.0


def render_one(name, gltf_dir, staging_dir, output_dir, args):
    out_path = os.path.join(output_dir, name + ".png")
    if os.path.exists(out_path) and not args.overwrite:
        return "skip"

    staged_gltf = stage_model(name, gltf_dir, staging_dir)
    reset_scene()
    import_gltf(staged_gltf)
    fit_model_to_unit()
    setup_camera(args)
    setup_lighting(args.flat)
    setup_render(args)

    bpy.context.scene.render.filepath = out_path
    bpy.ops.render.render(write_still=True)
    return "ok"


def main():
    args = parse_args()
    os.makedirs(args.output, exist_ok=True)
    staging_dir = args.staging or os.path.join(args.output, "_staging")
    prepare_staging(args.gltf_dir, args.textures_dir, staging_dir)

    names = sorted(
        f[:-5] for f in os.listdir(args.gltf_dir) if f.lower().endswith(".gltf")
    )
    if args.only:
        tokens = [t.strip().lower() for t in args.only.split(",") if t.strip()]
        names = [n for n in names if any(t in n.lower() for t in tokens)]
    if args.limit > 0:
        names = names[:args.limit]

    print("[render] 共 %d 个模型 -> %s" % (len(names), args.output))
    ok, skipped, failed = 0, 0, []
    total = len(names)
    for idx, name in enumerate(names, 1):
        try:
            result = render_one(name, args.gltf_dir, staging_dir, args.output, args)
            if result == "skip":
                skipped += 1
            else:
                ok += 1
            print("[%d/%d] %s : %s" % (idx, total, name, result))
        except Exception as exc:
            failed.append((name, str(exc)))
            print("[%d/%d] %s : FAILED - %s" % (idx, total, name, exc))
            traceback.print_exc()

    print("[done] 成功 %d / 跳过 %d / 失败 %d" % (ok, skipped, len(failed)))
    if failed:
        log_path = os.path.join(args.output, "failed.txt")
        with open(log_path, "w", encoding="utf-8") as f:
            for name, err in failed:
                f.write("%s\t%s\n" % (name, err))
        print("[done] 失败清单: %s" % log_path)


if __name__ == "__main__":
    main()
