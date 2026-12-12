import pathlib
import subprocess
import sys

patch = pathlib.Path(sys.argv[1]).read_bytes().decode("utf-8-sig").replace("\r\n", "\n").encode("utf-8")
for args in (["--check"], []):
    subprocess.run(["git", "apply", *args, "-"], input=patch, check=True)
