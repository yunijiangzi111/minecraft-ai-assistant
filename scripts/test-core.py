"""Compile and run the Windows probe suite without a game installation."""
from hashlib import sha256
from pathlib import Path
import os
import subprocess
import sys
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
ARTIFACTS = {
    "com/google/code/gson/gson/2.10.1/gson-2.10.1.jar": "4241c14a7727c34feea6507ec801318a3d4a90f070e4525681079fb94ee4c593",
    "net/java/dev/jna/jna/5.14.0/jna-5.14.0.jar": "34ed1e1f27fa896bca50dbc4e99cf3732967cec387a7a0d5e3486c09673fe8c6"
}


def main():
    if sys.platform != "win32":
        raise SystemExit("The credential tests require Windows.")
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        jars = []
        for artifact, expected in ARTIFACTS.items():
            jar = work / Path(artifact).name
            if len(sys.argv) > 1:
                data = (Path(sys.argv[1]) / jar.name).read_bytes()
            else:
                url = "https://repo.maven.apache.org/maven2/" + artifact
                with urllib.request.urlopen(url, timeout=60) as response:
                    data = response.read()
            if sha256(data).hexdigest() != expected:
                raise SystemExit(f"SHA-256 mismatch for {jar.name}")
            jar.write_bytes(data)
            jars.append(str(jar))

        tests = sorted(Path("src/probeTest/java").rglob("*.java"))
        if not tests:
            raise SystemExit("Missing probe suite")
        subprocess.run([
            "javac", "-J-XX:ActiveProcessorCount=2", "--release", "21",
            "-proc:none", "-encoding", "UTF-8", "-d", tmp,
            "-classpath", os.pathsep.join(jars), "-sourcepath", "src/main/java",
            *map(str, tests)
        ], check=True)
        subprocess.run([
            "java", "-XX:ActiveProcessorCount=2", "-Dfile.encoding=UTF-8",
            "-Dmcassistant.fullTimeouts=true", "-cp",
            os.pathsep.join([tmp, *jars, "src/main/resources"]),
            "mcassistant.probe.ProbeTest"
        ], check=True, timeout=360)


if __name__ == "__main__":
    os.chdir(ROOT)
    main()
