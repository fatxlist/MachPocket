# SPDX-License-Identifier: MIT
"""Build a test-only IPA with more than twelve imports in reverse ZIP order."""
from pathlib import Path
import subprocess
import sys
import zipfile

clang, ld = sys.argv[1:]
out = Path("build/many")
out.mkdir(exist_ok=True)

def compile_unit(name, source, *args):
    obj = out / (name + ".o")
    subprocess.run([clang, "-target", "arm64-apple-ios15", "-O2", "-ffreestanding",
                    "-fno-stack-protector", "-x", "c", "-c", "-", "-o", obj],
                   input=source, text=True, check=True)
    subprocess.run([ld, "-arch", "arm64", "-platform_version", "ios", "15.0", "15.0",
                    "-o", out / name, obj, *args], check=True)

libs = []
names = [f"f{i}" for i in range(1, 14)]
for i, name in enumerate(names, 1):
    lib = name + ".dylib"
    compile_unit(lib, f"int {name}(void){{return {i};}}", "-dylib", "-install_name", "@rpath/" + lib)
    libs.append(out / lib)
source = "".join(f"int {name}(void);" for name in names)
source += "int main(void){return " + "+".join(name + "()" for name in names) + ";}"
compile_unit("Many", source, "-fixup_chains", "-Lexample", "-lSystem", *libs)
root = "Payload/Many.app/"
with zipfile.ZipFile("build/Many.ipa", "w", zipfile.ZIP_DEFLATED) as z:
    z.write(out / "Many", root + "Many")
    for i in range(10):
        z.writestr(root + f"Frameworks/Unused{i}.framework/Unused{i}", b"invalid")
    for lib in reversed(libs):
        z.write(lib, root + "Frameworks/" + lib.name)

# Duplicate an imported path, not merely its basename.
import warnings
with zipfile.ZipFile("build/Duplicate.ipa", "w") as z, warnings.catch_warnings():
    warnings.filterwarnings("ignore", message="Duplicate name:")
    z.write(out / "Many", root + "Many")
    for lib in libs + libs[:1]:
        z.write(lib, root + "Frameworks/" + lib.name)
