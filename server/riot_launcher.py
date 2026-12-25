"""Restart this checkout's local RiftMind service without exposing the Riot key."""
import getpass
import os
from pathlib import Path
import re
import signal
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parent.parent
ITEM = ["-s", "RiftMind.RiotAPI", "-a", "development"]
SECURITY = "/usr/bin/security"


def output(*args):
    return subprocess.check_output(args, text=True, stderr=subprocess.DEVNULL).strip()


def listener():
    result = subprocess.run(["/usr/sbin/lsof", "-nP", "-iTCP:8098", "-sTCP:LISTEN", "-t"],
                            capture_output=True, text=True)
    if result.returncode == 1 and not result.stdout and not result.stderr:
        return None
    pids = set(result.stdout.split())
    if result.returncode or len(pids) != 1:
        raise SystemExit("无法确认 8098 的占用者，未停止任何进程。")
    return int(pids.pop())


def owned(pid):
    cwd = output("/usr/sbin/lsof", "-a", "-p", str(pid), "-d", "cwd", "-Fn")
    command = output("/bin/ps", "-ww", "-p", str(pid), "-o", "command=")
    # Only the Java main class launched from this checkout, never a process identified by port alone.
    return (f"n{ROOT / 'server'}" in cwd.splitlines()
            and re.match(r"^(?:.*/)?java -cp ", command) is not None
            and command.endswith(" riftmind.RiftMind"))


def stop_previous(pid):
    if pid is None or listener() is None:
        return
    if listener() != pid or not owned(pid):
        raise SystemExit("8098 的占用者已变化，取消重启。")
    print("正在关闭上一版 RiftMind…", flush=True)
    os.kill(pid, signal.SIGTERM)
    for _ in range(80):
        if listener() is None:
            return
        time.sleep(0.1)
    raise SystemExit("8098 尚未释放，请稍后重试。")


def stored():
    result = subprocess.run([SECURITY, "find-generic-password", *ITEM, "-w"],
                            capture_output=True, text=True)
    if result.returncode == 44:  # errSecItemNotFound
        return ""
    if result.returncode:
        raise SystemExit("钥匙串读取失败或已取消。原服务保持运行。")
    return result.stdout.strip()


def credential(renew):
    if not renew:
        key = os.getenv("RIOT_API_KEY", "").strip() or stored()
        if key:
            return key
    if input("保存到 Mac 登录钥匙串，方便下次双击重启？[y/N] ").strip().lower() in ("y","yes"):
        print("请在系统密码提示中粘贴 Riot API Key（不是 Mac 密码）。如要求确认，再粘贴一次。",flush=True)
        # -w must be last so security reads the secret directly from the terminal.
        subprocess.run([SECURITY,"add-generic-password",*ITEM,"-U","-w"],check=True)
        return stored()
    return getpass.getpass("请输入 Riot API Key（仅本次使用）：").strip()


def main():
    if sys.argv[1:] not in ([],["--renew"]):
        raise SystemExit("用法：./riot.command [--renew]")
    pid = listener()
    if pid is not None and not owned(pid):
        raise SystemExit("8098 被其他服务占用，未停止该进程。")
    key = credential("--renew" in sys.argv)
    if not re.fullmatch(r"RGAPI-[A-Za-z0-9-]+", key):
        raise SystemExit("密钥格式异常，原服务未停止。请双击 renew-riot.command 重新输入。")
    stop_previous(pid)
    os.chdir(ROOT)
    os.environ["RIOT_API_KEY"] = key
    os.execv("./start.command", ["./start.command","--readonly"])


if __name__ == "__main__":
    try:
        main()
    except (KeyboardInterrupt, EOFError):
        raise SystemExit("已取消。")
    except (OSError, subprocess.CalledProcessError):
        raise SystemExit("无法完成重启，请检查本机进程或钥匙串访问权限。")
