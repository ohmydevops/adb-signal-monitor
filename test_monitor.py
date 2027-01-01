import unittest
from unittest.mock import patch
import monitor

class RadioTest(unittest.TestCase):
    @patch("monitor.shell",return_value="""00000,00001
LTE,LTE
Demo
  Phone Id=0
    mServiceState={mChannelNumber=100, mBands=[1]}
    mSignalStrength=LTE: rssi=-60 rsrp=-88 rsrq=-12 rssnr=5 cqi=2147483647
  Phone Id=1
    mSignalStrength=LTE: rssi=-65 rsrp=-95 rsrq=-10 rssnr=0
""")
    def test_minute(self,_):
        sample=monitor.read()
        sample["t"]=60
        rows={}
        monitor.aggregate(rows,sample)
        sample["s"][0][2]=-82
        monitor.aggregate(rows,sample)
        a,b=rows.values()
        self.assertEqual(a["stats"]["2"],[-170,2,-88,-82])
        self.assertNotIn("7",a["stats"])
        self.assertEqual(b["stats"]["4"],[0,2,0,0])
        sample["t"]=120
        monitor.aggregate(rows,sample)
        self.assertEqual(len(rows),4)

class ConnectionTest(unittest.TestCase):
    def test_access_errors(self):
        for err,expected in [('device unauthorized','Authorization'),('no devices/emulators found','Phone disconnected'),('device offline','Phone offline'),('run-as: unknown package','Probe unavailable')]:
            exc=monitor.subprocess.CalledProcessError(1,'adb',stderr=err)
            self.assertTrue(monitor.diagnose(exc).startswith(expected))

    @patch('monitor.time.sleep')
    @patch('monitor.uuid.uuid4')
    @patch('monitor.shell')
    def test_skip_previous_measurement(self,shell,job,sleep):
        job.return_value.hex='current'
        shell.side_effect=['','','previous 5 10 20','current 120 2000 1000']
        result=monitor.speed(-2)
        self.assertEqual((result['down'],result['up'],result['latency']),(16,8,120))

class DeviceStatsTest(unittest.TestCase):
    def test_live_usage(self):
        previous = []
        first = monitor.device_stats("\ncpu 10 0 10 80 0", previous)
        self.assertNotIn("cpu", first)
        stats = monitor.device_stats("""
cpu 20 0 20 155 5
MemTotal: 1000 kB
MemAvailable: 320 kB
disk: 1200 840
Physical size: 1440x3088
  status: 2
""", previous)
        self.assertEqual(stats, dict(cpu=20, ram=[680,1000], disk=[840,1200],
                                     screen="1440x3088", charging=2))

class RegistrationTest(unittest.TestCase):
    def test_cell_indication_is_not_registration(self):
        raw = 'domain=PS transportType=WWAN registrationState=HOME accessNetworkTechnology=LTE isNrAvailable = true'
        self.assertEqual(monitor.registration(raw),dict(registered='LTE',nr='true'))
        for other in [raw.replace('HOME','DENIED'),raw.replace('WWAN','WLAN'),raw.replace('PS','CS'),'']:
            self.assertEqual(monitor.registration(other),dict(registered=None,nr=None))

class RetryTest(unittest.TestCase):
    @patch('monitor.target','test-usb')
    @patch('monitor.read')
    @patch.object(monitor.Recovery,'reconnect')
    def test_three_attempts_then_passive_recovery(self,reconnect,read):
        recovery=monitor.Recovery()
        read.side_effect=[OSError() for _ in range(5)]+[{'t':1},OSError()]
        samples=[recovery.sample([]) for _ in range(7)]
        self.assertEqual([s['attempt'] for s in samples[:5]],[0,1,2,3,3])
        self.assertEqual([s['failed'] for s in samples[:5]],[False,False,False,True,True])
        self.assertEqual(reconnect.call_count,3)
        self.assertNotEqual(samples[4]['incident'],samples[-1]['incident'])
        self.assertEqual(samples[-1]['attempt'],0)

    @patch('monitor.target','demo._adb-tls-connect._tcp')
    @patch('monitor.adb')
    def test_only_remembered_wifi(self,adb):
        recovery=monitor.Recovery()
        recovery.alias='demo'
        adb.side_effect=['List of devices attached','other _adb-tls-connect._tcp 192.0.2.1:1234\ndemo _adb-tls-connect._tcp 192.0.2.2:5678','connected to 192.0.2.2:5678']
        recovery.reconnect()
        adb.assert_called_with('connect','192.0.2.2:5678',timeout=5)
