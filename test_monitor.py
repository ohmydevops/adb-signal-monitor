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
