#!/usr/bin/env python3
"""Complete the default-SMS UI on a disposable emulator and verify pre-existing SMS."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial',default='emulator-5556')
    parser.add_argument('--expected',default='SENSE_HANDOVER_EXISTING_SMS')
    args=parser.parse_args()
    if not args.serial.startswith('emulator-'):parser.error('Disposable emulators only')
    adb=Path(os.environ['ANDROID_HOME'])/'platform-tools/adb'
    def run(*parts):return subprocess.check_output([str(adb),'-s',args.serial,*parts],text=True,timeout=40)
    def tap(node):
        x1,y1,x2,y2=map(int,re.findall(r'\d+',node.get('bounds')))
        run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
    end=time.monotonic()+65
    selected=False;last=''
    while time.monotonic()<end:
        run('shell','uiautomator','dump','/sdcard/messages-role-test.xml')
        nodes=list(ET.fromstring(run('shell','cat','/sdcard/messages-role-test.xml')).iter('node'))
        text='\n'.join(n.get('text','') for n in nodes)
        if text!=last:print(text,flush=True);last=text
        if args.expected in text:
            print('PASS: pre-existing SMS is visible after default-SMS handover',flush=True);return
        if 'No SMS or MMS conversations' in text or 'No conversations' in text:
            holder=run('shell','cmd','role','get-role-holders','--user','0','android.app.role.SMS').strip()
            if holder=='dev.sense.messages':print('Default granted; inbox is still empty',flush=True)
        for node in nodes:
            label=node.get('text','');package=node.get('package','')
            if package=='dev.sense.messages' and label.startswith('Tap to make Sense Messages'):
                tap(node);selected=False;break
            if package in ('com.google.android.permissioncontroller','com.android.permissioncontroller'):
                if label=='Sense Messages' and not selected:tap(node);selected=True;break
                if label.lower() in ('set as default','set default','allow') and node.get('enabled')=='true':tap(node);break
            if package=='com.android.settings':
                print('Notification-settings detour; returning to Messages',flush=True);run('shell','input','keyevent','4');break
        time.sleep(.3)
    raise SystemExit('FAIL: pre-existing SMS did not appear after handover')


if __name__=='__main__':main()
