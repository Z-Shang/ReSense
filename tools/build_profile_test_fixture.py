#!/usr/bin/env python3
"""Build a local-only app/DPC/widget fixture for disposable managed-profile tests."""
import os
from pathlib import Path
import subprocess
import zipfile

ROOT=Path(__file__).resolve().parent.parent
PACKAGE='dev.sense.launcher.profiletest.fixture'

def build():
    work=ROOT/'.toolchain/profile-fixture';work.mkdir(parents=True,exist_ok=True)
    sdk=Path(os.environ['ANDROID_HOME']);java=Path(os.environ['JAVA_HOME'])/'bin';tools=sdk/'build-tools/35.0.0';platform=sdk/'platforms/android-35/android.jar'
    def run(*args):subprocess.run(list(map(str,args)),check=True)
    (work/'res/xml').mkdir(parents=True,exist_ok=True);(work/'res/layout').mkdir(parents=True,exist_ok=True)
    (work/'res/xml/admin.xml').write_text('<device-admin xmlns:android="http://schemas.android.com/apk/res/android"><uses-policies/></device-admin>')
    (work/'res/xml/widget.xml').write_text('<appwidget-provider xmlns:android="http://schemas.android.com/apk/res/android" android:minWidth="100dp" android:minHeight="50dp" android:initialLayout="@layout/widget" android:resizeMode="horizontal|vertical" android:widgetCategory="home_screen"/>')
    (work/'res/layout/widget.xml').write_text('<TextView xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="match_parent" android:text="Profile widget fixture"/>')
    manifest=work/'AndroidManifest.xml'
    manifest.write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{PACKAGE}">
      <uses-sdk android:minSdkVersion="35" android:targetSdkVersion="35"/>
      <application android:label="Sense Profile Fixture" android:icon="@android:drawable/sym_def_app_icon" android:testOnly="true" android:debuggable="true">
        <activity android:name=".Main" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity>
        <receiver android:name=".Admin" android:permission="android.permission.BIND_DEVICE_ADMIN" android:exported="true"><meta-data android:name="android.app.device_admin" android:resource="@xml/admin"/><intent-filter><action android:name="android.app.action.DEVICE_ADMIN_ENABLED"/></intent-filter></receiver>
        <receiver android:name=".Widget" android:exported="false"><intent-filter><action android:name="android.appwidget.action.APPWIDGET_UPDATE"/></intent-filter><meta-data android:name="android.appwidget.provider" android:resource="@xml/widget"/></receiver>
      </application></manifest>''')
    sources=work/'src';sources.mkdir(exist_ok=True)
    (sources/'Admin.java').write_text(f'package {PACKAGE}; public final class Admin extends android.app.admin.DeviceAdminReceiver {{}}')
    (sources/'Main.java').write_text(f'''package {PACKAGE}; public final class Main extends android.app.Activity {{
      public void onCreate(android.os.Bundle state){{super.onCreate(state);var dpm=getSystemService(android.app.admin.DevicePolicyManager.class);if(dpm.isProfileOwnerApp(getPackageName()))dpm.addCrossProfileWidgetProvider(new android.content.ComponentName(this,Admin.class),getPackageName());var label=new android.widget.TextView(this);label.setText("Profile fixture "+android.os.Process.myUserHandle());setContentView(label);}}
    }}''')
    (sources/'Widget.java').write_text(f'''package {PACKAGE}; public final class Widget extends android.appwidget.AppWidgetProvider {{
      public void onUpdate(android.content.Context c,android.appwidget.AppWidgetManager manager,int[] ids){{for(int id:ids){{var views=new android.widget.RemoteViews(c.getPackageName(),android.R.layout.simple_list_item_1);views.setTextViewText(android.R.id.text1,"Profile widget "+android.os.Process.myUserHandle());manager.updateAppWidget(id,views);}}}}
    }}''')
    compiled=work/'resources.zip';unsigned=work/'unsigned.apk';classes=work/'classes';classes.mkdir(exist_ok=True);dex=work/'dex';dex.mkdir(exist_ok=True)
    run(tools/'aapt2','compile','--dir',work/'res','-o',compiled)
    run(tools/'aapt2','link','-o',unsigned,'--manifest',manifest,'-I',platform,compiled)
    run(java/'javac','-source','17','-target','17','-classpath',platform,'-d',classes,*sources.glob('*.java'))
    jar=work/'fixture.jar';run(java/'jar','--create','--file',jar,'-C',classes,'.')
    from build_shared_framework import d8_command
    run(*d8_command(),'--min-api','35','--lib',platform,'--output',dex,jar)
    with zipfile.ZipFile(unsigned,'a',zipfile.ZIP_DEFLATED) as apk:
        for path in dex.glob('*.dex'):apk.write(path,path.name)
    aligned=work/'aligned.apk';run(tools/'zipalign','-f','4',unsigned,aligned)
    result=work/'fixture.apk';run(tools/'apksigner','sign','--ks',Path(os.environ['ANDROID_USER_HOME'])/'debug.keystore','--ks-key-alias','androiddebugkey','--ks-pass','pass:android','--out',result,aligned)
    return result

if __name__=='__main__':print(build())
