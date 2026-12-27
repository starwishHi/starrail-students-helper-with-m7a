#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
不依赖 Gradle 的直编译打包脚本（使用本机 Android SDK + JDK）。
用法: python build_apk.py
"""
import os
import re
import secrets
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build" / "manual"
DIST = ROOT / "dist"


def find_sdk() -> Path:
    env = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    candidates = [env, os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")]
    for c in candidates:
        if c and Path(c).exists():
            return Path(c)
    raise SystemExit("未找到 Android SDK，请设置 ANDROID_HOME")


def run(cmd, label):
    print(f"\n=== {label} ===")
    print(" ".join(str(x) for x in cmd[:6]) + (" ..." if len(cmd) > 6 else ""))
    p = subprocess.run([str(x) for x in cmd], capture_output=True, text=True, encoding="utf-8", errors="replace")
    if p.stdout.strip():
        print(p.stdout.strip()[-6000:])
    if p.stderr.strip():
        print(p.stderr.strip()[-6000:])
    if p.returncode != 0:
        raise SystemExit(f"{label} 失败，退出码 {p.returncode}")


def version_key(p: Path):
    nums = re.findall(r"\d+", p.name)
    return tuple(int(x) for x in nums)


def read_props(path: Path) -> dict:
    props = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            props[k.strip()] = v.strip()
    return props


def main():
    sdk = find_sdk()
    platforms_dir = sdk / "platforms"
    platform_dir = sorted(platforms_dir.glob("android-*"), key=version_key)[-1]
    android_jar = platform_dir / "android.jar"

    bt_dir = sdk / "build-tools"
    preferred = bt_dir / "36.1.0"
    build_tools = preferred if preferred.exists() else sorted(
        [p for p in bt_dir.glob("*") if p.is_dir()], key=version_key)[-1]
    aapt2 = build_tools / ("aapt2.exe" if os.name == "nt" else "aapt2")
    d8 = build_tools / ("d8.bat" if os.name == "nt" else "d8")
    zipalign = build_tools / ("zipalign.exe" if os.name == "nt" else "zipalign")
    apksigner = build_tools / ("apksigner.bat" if os.name == "nt" else "apksigner")

    if BUILD.exists():
        shutil.rmtree(BUILD)
    BUILD.mkdir(parents=True)
    DIST.mkdir(parents=True, exist_ok=True)
    gen_dir = BUILD / "gen"
    classes_dir = BUILD / "classes"
    dex_dir = BUILD / "dex"
    gen_dir.mkdir()
    classes_dir.mkdir()
    dex_dir.mkdir()

    # 密钥库与密码仅保存在本地（已被 .gitignore 忽略），首次运行自动生成随机密码。
    keystore_dir = ROOT / "keystore"
    keystore_dir.mkdir(exist_ok=True)
    props_path = keystore_dir / "keystore.properties"
    keystore = keystore_dir / "m7auto.jks"

    if not props_path.exists():
        password = secrets.token_hex(16)
        if keystore.exists():
            # 兼容已有密钥库但还没有 properties 文件的本地环境：需通过环境变量提供密码
            password = os.environ.get("M7AUTO_KEYSTORE_PASS")
            if not password:
                raise SystemExit("检测到已有 m7auto.jks 但缺少 keystore/keystore.properties，请先设置环境变量 M7AUTO_KEYSTORE_PASS 或手动创建该配置文件。")
        else:
            java_home = os.environ.get("JAVA_HOME")
            keytool = (Path(java_home) / "bin" / ("keytool.exe" if os.name == "nt" else "keytool")) if java_home else None
            if not keytool or not keytool.exists():
                keytool_path = shutil.which("keytool")
                keytool = Path(keytool_path) if keytool_path else keytool
            run([
                str(keytool), "-genkeypair", "-v", "-keystore", keystore,
                "-storetype", "PKCS12", "-keyalg", "RSA", "-keysize", "2048",
                "-validity", "10950", "-alias", "m7auto",
                "-storepass", password, "-keypass", password,
                "-dname", "CN=M7AutoTimer, OU=Personal, O=M7Auto, C=CN"
            ], "生成自签名密钥库（仅存于本地，不会提交到 Git）")
        props_path.write_text(
            "storeFile=m7auto.jks\n"
            "keyAlias=m7auto\n"
            f"storePassword={password}\n"
            f"keyPassword={password}\n",
            encoding="utf-8",
        )

    ks_props = read_props(props_path)
    password = ks_props["storePassword"]

    compiled_zip = BUILD / "compiled_res.zip"
    base_apk = BUILD / "base.apk"
    run([aapt2, "compile", "--dir", ROOT / "app/src/main/res", "-o", compiled_zip], "aapt2 编译资源")
    run([
        aapt2, "link", "-o", base_apk, "-I", android_jar,
        "--manifest", ROOT / "app/src/main/AndroidManifest.xml",
        "--java", gen_dir,
        "--min-sdk-version", "26", "--target-sdk-version", "34",
        "--version-code", "1", "--version-name", "1.0",
        compiled_zip
    ], "aapt2 链接资源并生成 R.java")

    srcs = list((ROOT / "app/src/main/java").rglob("*.java")) + list(gen_dir.rglob("*.java"))
    run([
        "javac", "-J-Duser.language=en", "-encoding", "UTF-8", "--release", "11",
        "-cp", android_jar,
        "-d", classes_dir
    ] + srcs, "javac 编译 Java 源码")

    class_files = list(classes_dir.rglob("*.class"))
    run([
        d8, "--release", "--min-api", "26", "--lib", android_jar,
        "--output", dex_dir
    ] + class_files, "d8 生成 classes.dex")

    dex_file = dex_dir / "classes.dex"
    unsigned_in = BUILD / "unsigned_in.apk"
    with zipfile.ZipFile(base_apk, "r") as zin, zipfile.ZipFile(unsigned_in, "w") as zout:
        for info in zin.infolist():
            if info.filename == "classes.dex":
                continue
            zout.writestr(info, zin.read(info.filename))
        zi = zipfile.ZipInfo("classes.dex", date_time=(2026, 1, 1, 0, 0, 0))
        zi.compress_type = zipfile.ZIP_STORED
        zout.writestr(zi, dex_file.read_bytes())

    aligned_apk = BUILD / "aligned.apk"
    run([zipalign, "-f", "-p", "4", unsigned_in, aligned_apk], "zipalign 对齐")

    out_apk = DIST / "M7AutoTimer-v1.0.apk"
    if out_apk.exists():
        out_apk.unlink()
    run([
        apksigner, "sign",
        "--ks", keystore_dir / ks_props.get("storeFile", "m7auto.jks"),
        "--ks-key-alias", ks_props.get("keyAlias", "m7auto"),
        "--ks-pass", f"pass:{password}", "--key-pass", f"pass:{ks_props.get('keyPassword', password)}",
        "--v1-signing-enabled", "true", "--v2-signing-enabled", "true",
        "--out", out_apk, aligned_apk
    ], "apksigner 签名")

    run([apksigner, "verify", "--verbose", "--print-certs", out_apk], "校验 APK 签名")

    print(f"\n打包完成！\nAPK: {out_apk}\n大小: {out_apk.stat().st_size / 1024:.1f} KB")


if __name__ == "__main__":
    main()
