"""Smoke test a published Sounds JAR in an isolated localhost Lavalink instance."""
import concurrent.futures, json, os, secrets, shutil, socket, subprocess, sys, tempfile, time, urllib.request
from pathlib import Path
server, jar, config = (Path(arg).resolve() for arg in sys.argv[1:])
version = jar.stem.removeprefix("Sounds-")
with tempfile.TemporaryDirectory() as root:
    folder = Path(root)
    (folder / "plugins").mkdir()
    shutil.copy(jar, folder / "plugins")
    shutil.copy(config, folder / "application.yml")
    password = secrets.token_hex(32)
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        port = s.getsockname()[1]
    def get(path):
        req = urllib.request.Request(f"http://127.0.0.1:{port}/v4/{path}", headers={"Authorization": password})
        with urllib.request.urlopen(req, timeout=5) as response:
            return json.load(response)
    proc = subprocess.Popen(["java", "-jar", str(server), "--server.address=127.0.0.1", f"--server.port={port}"],
        cwd=root, env={"PATH":os.environ["PATH"],"LAVALINK_SERVER_PASSWORD":password},
        stdout=subprocess.DEVNULL,stderr=subprocess.STDOUT)
    try:
        for i in range(100):
            if proc.poll() is not None:
                raise RuntimeError("Lavalink exited during startup")
            try:
                info=get("info")
                break
            except OSError:
                time.sleep(1)
        else:
            raise TimeoutError("Lavalink startup")
        assert any(p["name"]=="sounds" and p["version"]==version for p in info["plugins"])
        assert get("sounds/diagnostics")["status"]["version"]==version
        assert get("sounds/engine")["setupFailures"]==0
        paths = "status health quality speed stats providers performance engine diagnostics filters mirrors routes".split()
        with concurrent.futures.ThreadPoolExecutor(8) as pool:
            for result in pool.map(get, ["sounds/"+p for p in paths]*10):
                assert isinstance(result,dict)
        print(f"Sounds {version} loaded, 120 authenticated requests passed")
    finally:
        proc.terminate()
        try:
            proc.wait(10)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait()
