#!/usr/bin/env python3
"""Disposable Android managed-profile integration; restores Home and removes owned fixtures."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import time

ROOT=Path(__file__).resolve().parent.parent
PACKAGE='dev.sense.launcher.profiletest.fixture'
RUNNER='dev.sense.launcher.test/dev.sense.launcher.WeatherSceneInstrumentation'

def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--serial',default='emulator-5556');args=parser.parse_args()
    if not args.serial.startswith('emulator-'):parser.error('Disposable emulators only')
    adb=Path(os.environ['ANDROID_HOME'])/'platform-tools/adb';work_id=None;installed=False
    def run(*parts):
        result=subprocess.run([str(adb),'-s',args.serial,*map(str,parts)],capture_output=True,text=True,timeout=180)
        if result.returncode:raise RuntimeError(str(parts)+': '+result.stdout+result.stderr)
        return result.stdout
    def suite(name,**extras):
        command=['shell','am','instrument','-w','-e','suite',name]
        for key,value in extras.items():command+=['-e',key,str(value)]
        output=run(*command,RUNNER);print(output,flush=True)
        if 'INSTRUMENTATION_CODE: -1' not in output or 'INSTRUMENTATION_RESULT: error=' in output:raise RuntimeError('Profile suite failed: '+name)
        return output
    for _ in range(90):
        try:
            if run('shell','getprop','sys.boot_completed').strip()=='1':break
        except RuntimeError:pass
        time.sleep(1)
    else:raise RuntimeError('Emulator did not boot')
    if PACKAGE in run('shell','pm','list','packages','--user','0',PACKAGE):raise RuntimeError('Fixture already present; refusing to modify it')
    homes=run('shell','cmd','role','get-role-holders','--user','0','android.app.role.HOME').split()
    try:
        print(run('install','-r',ROOT/'build/outputs/shared-debug/launcher-debug.apk'),flush=True)
        print(run('install','-r',ROOT/'build/outputs/shared-debug/launcher-debug-androidTest.apk'),flush=True)
        print(run('install','-t',ROOT/'.toolchain/profile-fixture/fixture.apk'),flush=True);installed=True
        created=run('shell','pm','create-user','--profileOf','0','--managed','Sense_Profile_Test');print(created,flush=True)
        match=re.search(r'created user id (\d+)',created)
        if not match:raise RuntimeError('Could not create test managed profile')
        work_id=int(match.group(1));(ROOT/'.toolchain/profile-test-state.json').write_text(json.dumps({'work_user':work_id,'home':homes})+'\n')
        print(run('shell','am','start-user','-w',work_id),flush=True)
        print(run('shell','cmd','package','install-existing','--user',work_id,PACKAGE),flush=True)
        print(run('shell','dpm','set-profile-owner','--user',work_id,PACKAGE+'/.Admin'),flush=True)
        run('shell','settings','--user',work_id,'put','secure','user_setup_complete','1')
        run('shell','am','start','--user',work_id,'-n',PACKAGE+'/.Main')
        run('shell','cmd','role','add-role-holder','--user','0','android.app.role.HOME','dev.sense.launcher')
        output=suite('profiles',work_id=work_id);match=re.search(r'INSTRUMENTATION_RESULT: work_serial=(\d+)',output)
        if not match:raise RuntimeError('Missing tested profile serial')
        serial=int(match.group(1));print(run('shell','pm','remove-user',work_id),flush=True);work_id=None
        suite('profiles_removed',removed_serial=serial)
    finally:
        if work_id is not None:
            try:print(run('shell','pm','remove-user',work_id),flush=True)
            except Exception as error:print('Managed-profile cleanup failed: '+str(error),flush=True)
        for home in homes:run('shell','cmd','role','add-role-holder','--user','0','android.app.role.HOME',home)
        if not homes:run('shell','cmd','role','remove-role-holder','--user','0','android.app.role.HOME','dev.sense.launcher')
        if installed:print(run('shell','pm','uninstall','--user','0',PACKAGE),flush=True)
        print('Restored Home: '+run('shell','cmd','role','get-role-holders','--user','0','android.app.role.HOME').strip(),flush=True)

if __name__=='__main__':main()
