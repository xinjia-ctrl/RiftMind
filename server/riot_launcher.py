"""Restart this checkout's local RiftMind service without exposing the Riot key."""
import getpass
import http.client
import os
from pathlib import Path
import re
import signal
import ssl
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parent.parent
ITEM = ["-s", "RiftMind.RiotAPI", "-a", "development"]
CLOUD_ITEM = ["-s", "RiftMind.DeepSeek", "-a", "development"]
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
    # Match this checkout's packaged launcher and its legacy classpath equivalent.
    if f"n{ROOT / 'server'}" not in cwd.splitlines():
        return False
    return re.fullmatch(r"(?:/\S*/)?java (?:-jar target/riftmind-(?:6\.[1-7]|7\.[01234])\.0\.jar|-cp .+ riftmind\.RiftMind)", command) is not None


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


def stored(item=ITEM):
    result = subprocess.run([SECURITY, "find-generic-password", *item, "-w"],
                            capture_output=True, text=True)
    if result.returncode == 44:  # errSecItemNotFound
        return ""
    if result.returncode:
        raise SystemExit("钥匙串读取失败或已取消。原服务保持运行。")
    return result.stdout.strip()


def credential(renew, cloud=False):
    item = CLOUD_ITEM if cloud else ITEM
    label = "DeepSeek" if cloud else "Riot"
    variable = "DEEPSEEK_API_KEY" if cloud else "RIOT_API_KEY"
    if not renew:
        key = os.getenv(variable, "").strip() or stored(item)
        if key:
            return key
    if input(f"将 {label} 密钥保存到 Mac 登录钥匙串，方便下次双击重启？[y/N] ").strip().lower() in ("y","yes"):
        print(f"请在系统密码提示中粘贴 {label} API Key（不是 Mac 密码）。如要求确认，再粘贴一次。",flush=True)
        # -w must be last so security reads the secret directly from the terminal.
        subprocess.run([SECURITY,"add-generic-password",*item,"-U","-w"],check=True)
        return stored(item)
    return getpass.getpass(f"请输入 {label} API Key（仅本次使用）：").strip()


def check_riot():
    # Reuse launcher credentials without prompting for a new key or restarting Java.
    key = os.getenv("RIOT_API_KEY", "").strip() or stored(ITEM)
    if not re.fullmatch(r"RGAPI-[A-Za-z0-9-]+", key):
        raise SystemExit("未找到格式正确的 Riot 密钥。")
    context = ssl.create_default_context()
    system_ca = Path("/etc/ssl/cert.pem")
    if not context.get_ca_certs() and system_ca.is_file():
        context.load_verify_locations(cafile=str(system_ca))
    conn = http.client.HTTPSConnection("asia.api.riotgames.com", timeout=8, context=context)
    try:
        conn.request("GET", "/riot/account/v1/accounts/by-riot-id/RiftMindProbe93/JP1",
                     headers={"X-Riot-Token": key})
        status = conn.getresponse().status
    except ssl.SSLCertVerificationError:
        raise SystemExit("无法验证 Riot HTTPS 证书，请检查本机证书配置。") from None
    except (OSError, http.client.HTTPException):
        raise SystemExit("无法连接 Riot，未验证密钥。") from None
    finally:
        conn.close()
    if status in (200, 404):
        print(f"Riot Account-V1 HTTP {status}，测试查询未被拒绝。尚未验证真实对局。")
        return
    reason = {401: "未通过身份验证", 403: "拒绝访问，请检查密钥有效期和 API 权限",
              429: "请求受限，请稍后再试"}.get(status, "无法验证密钥")
    raise SystemExit(f"Riot Account-V1 HTTP {status}，{reason}。")


def main():
    if sys.argv[1:] == ["--check-riot"]:
        return check_riot()
    if sys.argv[1:] not in ([],["--renew"],["--deepseek"],["--deepseek","--renew"],
                            ["--deepseek","--renew-riot"]):
        raise SystemExit("用法：./riot.command [--check-riot | --renew | --deepseek [--renew | --renew-riot]]")
    pid = listener()
    if pid is not None and not owned(pid):
        raise SystemExit("8098 被其他服务占用，未停止该进程。")
    cloud = "--deepseek" in sys.argv
    key = credential("--renew-riot" in sys.argv or (not cloud and "--renew" in sys.argv))
    if not re.fullmatch(r"RGAPI-[A-Za-z0-9-]+", key):
        raise SystemExit("密钥格式异常，原服务未停止。请双击 renew-riot.command 重新输入。")
    if cloud:
        token = credential("--renew" in sys.argv, cloud=True)
        if not re.fullmatch(r"sk-[A-Za-z0-9_-]+", token):
            raise SystemExit("DeepSeek 密钥格式异常，原服务未停止。请运行 ./deepseek.command --renew 更新。")
        os.environ["DEEPSEEK_API_KEY"] = token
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
