"""Local dual-SIM monitor. Live radio and device readings, with radio-only history."""
import uuid, json, os, re, shutil, sqlite3, subprocess, sys, threading, time, webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent
def find_adb():
    override = os.getenv("ADB") or shutil.which("adb")
    if override:
        return override
    roots = [os.getenv("ANDROID_HOME"), os.getenv("ANDROID_SDK_ROOT"),
             Path.home()/"Library/Android/sdk", Path.home()/"Android/Sdk",
             Path(os.getenv("LOCALAPPDATA", Path.home()/"AppData/Local"))/"Android/Sdk"]
    name = "adb.exe" if os.name == "nt" else "adb"
    paths = [ROOT/"platform-tools"/name] + [Path(base)/"platform-tools"/name for base in roots if base]
    return next((str(path) for path in paths if path.is_file()), name)

ADB = find_adb()
ASSETS = {"/manifest.webmanifest":"application/manifest+json", "/sw.js":"text/javascript",
          "/icon-192.png":"image/png", "/icon-512.png":"image/png"}
DB = ROOT/"buffer.sqlite"
HOSTS = {"localhost:8765", "127.0.0.1:8765"}
state = {"error":"Checking phone…"}
lock = threading.Lock()
QUERY = """getprop gsm.sim.operator.numeric
getprop gsm.network.type
getprop ro.product.model
echo "DeviceName=$(settings get global device_name 2>/dev/null | head -1)"
dumpsys telephony.registry | grep -E '^  Phone Id=|^    m(SignalStrength|ServiceState)=' | head -6
dumpsys battery | grep -E '^  (level|temperature|status):'
head -1 /proc/stat
grep -E '^(MemTotal|MemAvailable):' /proc/meminfo
df -k /data | awk 'NR==2 {print "disk:", $2, $3}'
wm size
cmd wifi status | grep WifiInfo | grep -oE 'RSSI: -?[0-9]+'
"""

# Transport identifiers stay in memory and never enter the radio archive.
retry_requested = threading.Event()
choose_device = threading.Event()
target = None
FAILURES = (OSError, ValueError, subprocess.SubprocessError)

def adb(*args, timeout=4):
    return subprocess.check_output([ADB, *args], text=True, encoding="utf-8",
                                   errors="replace", stderr=subprocess.PIPE,
                                   timeout=timeout).strip()

def shell(command, timeout=7):
    selected = target
    return adb(*(["-s", selected] if selected else []), "shell", command, timeout=timeout)

class Recovery:
    delays = (1, 2, 4)

    def __init__(self):
        self.attempt = 0
        self.incident = None
        self.alias = None
        self.endpoint = None

    def remember(self):
        global target
        if target:
            return
        try:
            serial = adb("get-serialno")
            if not serial or serial == "unknown":
                return
            target = serial
            if "._adb-tls-connect._tcp" in serial:
                self.alias = serial.split("._adb-tls-connect._tcp")[0]
            elif re.fullmatch(r"[\w.\-\[\]:]+:\d+",serial):
                self.endpoint = serial
            if self.alias or self.endpoint:
                self.discover()
        except FAILURES:
            pass

    def discover(self):
        for line in adb("mdns","services").splitlines():
            parts = line.split()
            if len(parts)!=3 or parts[1].rstrip(".")!="_adb-tls-connect._tcp":
                continue
            name, _, address = parts
            if name==self.alias or (not self.alias and address==self.endpoint):
                self.alias, self.endpoint = name, address
                break

    def reconnect(self):
        global target
        if not target:
            adb("start-server")
            return
        devices = dict(row.split()[:2] for row in adb("devices").splitlines()[1:] if len(row.split())>=2)
        if devices.get(target) in ("device","unauthorized"):
            return
        if self.alias or self.endpoint:
            try:
                self.discover()
            except FAILURES:
                pass
            alias = self.alias+"._adb-tls-connect._tcp" if self.alias else None
            for serial in (alias,self.endpoint):
                if serial and devices.get(serial)=="device":
                    target=serial
                    return
            if self.endpoint:
                response=adb("connect",self.endpoint,timeout=5)
                if response.startswith(("connected to ","already connected to ")):
                    target=self.endpoint
                return
        if devices.get(target)=="offline":
            adb("-s",target,"reconnect")
        # For an unplugged USB cable, the next targeted shell read checks reattachment.

    def sample(self, previous):
        global state, target
        if retry_requested.is_set():
            retry_requested.clear()
            if choose_device.is_set():
                choose_device.clear()
                target=None
                self.alias=self.endpoint=None
                previous.clear()
            self.attempt=0
            self.incident=None
        if self.incident and self.attempt < 3:
            self.attempt+=1
            state=dict(state,attempt=self.attempt,failed=False)
            try:
                self.reconnect()
            except FAILURES:
                pass
        try:
            self.remember()
            data=read(previous)
            self.attempt=0
            self.incident=None
            return data
        except FAILURES as exc:
            previous.clear()
            if not self.incident:
                self.incident=uuid.uuid4().hex
            return dict(error=diagnose(exc),incident=self.incident,attempt=self.attempt,
                        failed=self.attempt==3,transport="wifi" if self.alias or self.endpoint else "usb" if target else "unknown")

    def delay(self):
        if not self.incident:
            return .7
        return self.delays[self.attempt] if self.attempt<3 else 4

def field(body, pattern, default=None):
    match = re.search(pattern, body)
    return match[1] if match else default

def number(body, key, low=-150, high=150):
    value = int(field(body, key+r"(-?\d+)", "2147483647"))
    return value if low <= value <= high else None

def device_stats(body, previous=None):
    stats = {"charging": number(body, r"\n  status: ", 1, 5),
             "screen": field(body, r"Physical size: (\d+x\d+)")}
    ticks = [int(n) for n in field(body, r"\ncpu +([0-9 ]+)", "").split()[:8]]
    if len(ticks) >= 5:
        current = sum(ticks), ticks[3] + ticks[4]
        if previous and current[0] > previous[0] and current[1] >= previous[1]:
            busy = 1 - (current[1] - previous[1]) / (current[0] - previous[0])
            if 0 <= busy <= 1:
                stats["cpu"] = round(100 * busy, 1)
        if previous is not None:
            previous[:] = current
    total = int(field(body, r"MemTotal:\s+(\d+)", "0"))
    free = int(field(body, r"MemAvailable:\s+(\d+)", "-1"))
    if total and 0 <= free <= total:
        stats["ram"] = [total - free, total]
    disk = re.search(r"disk: (\d+) (\d+)", body)
    if disk and int(disk[1]) > 0:
        stats["disk"] = [int(disk[2]), int(disk[1])]
    return stats

def registration(raw):
    # Packet-switched cellular registration only. Ignore Wi-Fi calling and voice.
    ps = re.search(r"domain=PS\s+transportType=WWAN\b(.*?)(?=NetworkRegistrationInfo|\n|$)", raw)
    if not ps or not re.search(r"\bregistrationState=(HOME|ROAMING)\b",ps[1]):
        return {"registered":None,"nr":None}
    rat=field(ps[1],r"accessNetworkTechnology=([A-Za-z0-9_+]+)")
    nr=None
    if rat in ("LTE","LTE_CA"):
        nr=field(ps[1],r"isNrAvailable\s*=\s*(true|false)")
        if re.search(r"\bnrState\s*=\s*CONNECTED\b",ps[1]):
            nr="connected"
    return {"registered":rat,"nr":nr}

def read(previous=None):
    codes, nets, model, body = shell(QUERY).split("\n", 3)
    if "permission denial" in body.lower():
        raise PermissionError("Android permission denied")
    slots = re.split(r"Phone Id=(\d+)", body)
    phones = dict(zip(slots[1::2], slots[2::2]))
    if not phones:
        raise ValueError()
    sims = []
    networks = []
    for i in range(2):
        raw = phones.get(str(i), "")
        networks.append(registration(raw))
        code = (codes.split(",")+["",""])[i]
        tech = (nets.split(",")+["",""])[i]
        name = {"43235":"Irancell", "43211":"Hamrah Aval"}.get(code)
        name = name or field(raw, r"mOperatorAlphaLong=([^,}]{1,35})", "SIM "+str(i+1))
        sig = field(raw, r"mSignalStrength=(.*)", "")
        bands = field(raw, r"mBands=\[([0-9, ]+)\]", "")
        service = field(raw, r"mDataRegState=\d+\(([A-Z_]+)\)", "UNKNOWN")
        sims.append([name, tech, number(sig," rsrp="), number(sig," rsrq="),
                     number(sig," rssnr="), number(sig,"lteLevel=",0,5),
                     number(sig," rssi="), number(sig," cqi=",0,15),
                     number(sig," ta=",0,1282), bands, number(raw,"mChannelNumber=",0,3300000),
                     number(raw,r"mCellBandwidths=\[",0,400000), service,
                     field(raw,"isUsingCarrierAggregation=(true|false)"),
                     field(raw,"mIsDataRoamingFromRegistration=(true|false)"),
                     number(sig,"ssRsrp = ?"),number(sig,"ssRsrq = ?"),number(sig,"ssSinr = ?")])
    name=field(body,r"(?m)^DeviceName=([^\r\n]*)","").strip()
    if name.lower() in ("","null","unknown","undefined") or "exception" in name.lower():
        name=model
    return dict(name=name[:100],networks=networks,device=device_stats(body, previous), t=time.time(), model=model, s=sims, b=number(body,"level: "),
                temp=number(body,"temperature: ",-500,1000), wifi=number(body,"RSSI: "))

def aggregate(rows, sample):
    for i, sim in enumerate(sample["s"]):
        minute = int(sample["t"]//60)
        key = json.dumps([minute,i,sim[0],sim[1],sim[9],sim[10],sim[12],sim[13],sim[14]])
        row = rows.setdefault(key,dict(key=key,m=minute,i=i,count=0,stats={},sim=sim))
        row["count"] += 1
        row["sim"] = sim
        for j in (2,3,4,5,6,7,8,11,15,16,17):
            v = sim[j]
            if v is None:
                continue
            a = row["stats"].setdefault(str(j),[0,0,v,v])
            a[:] = [a[0]+v,a[1]+1,min(a[2],v),max(a[3],v)]

def diagnose(exc):
    err = str(getattr(exc, "stderr", "")).lower()
    if "unauthorized" in err:
        return "Authorization required. Unlock the phone and allow USB debugging or pair over Wi-Fi."
    if "more than one" in err:
        return "Multiple ADB devices. Keep one connection or set ANDROID_SERIAL."
    if "offline" in err:
        return "Phone offline. Reconnect the cable or wireless debugging."
    if "no devices" in err or "not found" in err and "device" in err:
        return "Phone disconnected. Check Wi-Fi or the USB cable."
    if isinstance(exc, FileNotFoundError):
        return "ADB not found. Check the Platform Tools installation."
    if isinstance(exc, subprocess.TimeoutExpired):
        return "Phone not responding. Check the ADB connection."
    if "run-as" in err:
        return "Probe unavailable. Install the matching debug APK on the phone."
    if isinstance(exc, PermissionError) or "permission" in err or "denied" in err or "securityexception" in err:
        return "Access denied by Android. Check debugging permissions."
    return "Phone data unavailable. Check ADB and Android radio permissions."

buffer_lock = threading.Lock()
cleared = 0

def clear_buffer():
    global cleared
    with buffer_lock, sqlite3.connect(DB) as db:
        db.execute("DELETE FROM radio")
        db.commit()
        cleared = time.time()
        db.execute("VACUUM")
    return cleared

def poll():
    global state
    previous = []
    recovery = Recovery()
    rows = {}
    with sqlite3.connect(DB) as db:
        for k,data in db.execute("SELECT k,data FROM radio WHERE m=?", (int(time.time()//60),)):
            rows[k] = json.loads(data)
        epoch = cleared
        saved = 0
        while True:
            state = recovery.sample(previous)
            if "error" not in state:
                aggregate(rows,state)
            with buffer_lock:
                if epoch != cleared:
                    rows.clear()
                    epoch = cleared
                    saved = 0
                now = time.time()
                if now-saved >= 10:
                    with db:
                        db.execute("DELETE FROM radio WHERE m<=?", (int(now//60)-1440,))
                        for k,r in rows.items():
                            db.execute("INSERT OR REPLACE INTO radio VALUES(?,?,?,?)",
                                       (k,r["m"],now,json.dumps(r)))
                    rows = {k:r for k,r in rows.items() if r["m"]==int(now//60)}
                    saved = now
            retry_requested.wait(recovery.delay())

def speed(slot):
    pkg="local.signalmonitor.probe"
    shell(f"run-as {pkg} rm -f files/result")
    job=uuid.uuid4().hex
    started=shell(f"am start-foreground-service -n {pkg}/.Probe --ei slot {slot} --ez measure true --es job {job}")
    if "error" in started.lower() or "exception" in started.lower():
        return {"error":"Android could not start the probe. Check app permissions."}
    for _ in range(65):
        time.sleep(1)
        result=shell(f"run-as {pkg} sh -c 'if [ -f files/result ]; then cat files/result; fi'")
        if not result.startswith(job+" "):
            continue
        result=result[len(job)+1:]
        if result.startswith("Error"):
            for key, hint in [
                ("EPERM","Android blocked the direct route. Check VPN policy or choose Phone default."),
                ("SecurityException","Android denied the probe access to this network."),
                ("Missing SIM","No subscription found in this SIM slot."),
                ("Route unverified","Android could not verify the SIM route. No speed reported."),
                ("Selected network unavailable","Enable Wi-Fi on the phone." if slot==-1 else "Enable mobile data and select this SIM for data on the phone."),
                ("UnknownHost","Could not reach Cloudflare. Check DNS and internet access."),
                ("Timeout","Network timeout. Check the selected connection."),
                ("Offline","No active internet connection on the phone.")]:
                if key in result:
                    return {"error":hint}
            return {"error":"The phone could not complete the Cloudflare transfer."}
        if re.fullmatch(r"\d+ \d+ \d+",result):
            latency,down,up=map(int,result.split())
            return dict(t=time.time(),slot=slot,latency=latency,down=round(32000/down,2),up=round(8000/up,2))
    return {"error":"Test timed out. Check phone connectivity."}

class Handler(BaseHTTPRequestHandler):
    def valid(self):
        return self.headers.get("Host") in HOSTS and self.headers.get("Sec-Fetch-Site","none") in ("none","same-origin")
    def reply(self,obj,mime=None):
        html=isinstance(obj,bytes)
        data=obj if html else json.dumps(obj).encode()
        self.send_response(200)
        self.send_header("Content-Type",mime or ("text/html" if html else "application/json")+"; charset=utf-8")
        self.send_header("Content-Length",str(len(data)))
        self.send_header("Cache-Control","no-store")
        self.send_header("X-Frame-Options","DENY")
        self.end_headers()
        self.wfile.write(data)
    def do_GET(self):
        if not self.valid():
            return self.send_error(403)
        url=urlsplit(self.path)
        if url.path in ASSETS:
            return self.reply((ROOT/url.path[1:]).read_bytes(), ASSETS[url.path])
        if url.path=="/":
            return self.reply((ROOT/"index.html").read_bytes())
        if url.path=="/storage":
            return self.reply({"bytes":DB.stat().st_size})
        if url.path=="/live":
            return self.reply(state if url.query=="status" or "error" not in state else None)
        if url.path=="/sync" and re.fullmatch(r"[0-9]{1,12}(?:\.[0-9]{1,12})?",url.query):
            with sqlite3.connect(DB) as db:
                result=db.execute("SELECT updated,data FROM radio WHERE updated>? ORDER BY updated",
                                  (float(url.query),)).fetchall()
            return self.reply([[t,json.loads(r)] for t,r in result])
        self.send_error(404)
    def do_POST(self):
        if not self.valid() or self.headers.get("Origin")!="http://"+self.headers["Host"] or self.headers.get("X-Probe")!="1":
            return self.send_error(403)
        if self.path in ("/retry","/switch"):
            if self.path=="/switch":
                if not state.get("failed") or lock.locked():
                    return self.reply({"error":"Wait until the current operation finishes."})
                choose_device.set()
            retry_requested.set()
            return self.reply({"ok":True})
        if self.path=="/clear" and self.headers.get("X-Confirm")=="delete-history":
            if not lock.acquire(False):
                return self.reply({"error":"Wait for the speed test to finish."})
            try:
                return self.reply({"cleared":clear_buffer()})
            finally:
                lock.release()
        if self.path not in ("/test/-2","/test/-1","/test/0","/test/1"):
            return self.send_error(404)
        if not lock.acquire(False):
            return self.reply({"error":"Another test is running."})
        try:
            self.reply(speed(int(self.path.split("/")[-1])))
        except (OSError,subprocess.SubprocessError) as exc:
            self.reply({"error":diagnose(exc)})
        finally:
            lock.release()
    def log_message(self,*args):
        pass

if __name__=="__main__":
    try:
        server=ThreadingHTTPServer(("127.0.0.1",8765),Handler)
    except OSError:
        import http.client
        connection=http.client.HTTPConnection("127.0.0.1",8765,timeout=2)
        connection.request("GET","/manifest.webmanifest")
        if connection.getresponse().read() != (ROOT/"manifest.webmanifest").read_bytes():
            raise
        if "--quiet" not in sys.argv:
            webbrowser.open("http://127.0.0.1:8765/")
        sys.exit(0)
    print("Signal Monitor is running at http://127.0.0.1:8765/ — keep this window open.".replace("—","-"))
    with sqlite3.connect(DB) as db:
        db.execute("CREATE TABLE IF NOT EXISTS radio(k TEXT PRIMARY KEY,m INTEGER,updated REAL,data TEXT)")
    threading.Thread(target=poll,daemon=True).start()
    if "--quiet" not in sys.argv:
        webbrowser.open("http://127.0.0.1:8765/")
    server.serve_forever()
