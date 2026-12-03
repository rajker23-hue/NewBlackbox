"""Adds the Private Space lock + security layer to the NewBlackbox host app."""
import os, re, shutil, sys

SRC = 'privatespace'
DST = 'app/src/main/java/top/niunaijun/blackboxa/vault'
os.makedirs(DST, exist_ok=True)
for f in ('PrivateSpaceVault.kt', 'PrivateSpaceUi.kt'):
    shutil.copy(os.path.join(SRC, f), os.path.join(DST, f))
print('copied sources')

# ---- manifest ----
mp = 'app/src/main/AndroidManifest.xml'
s = open(mp, encoding='utf-8').read()

pat = re.compile(
    r'<intent-filter\b[^>]*>(?:(?!</intent-filter>).)*?android\.intent\.action\.MAIN(?:(?!</intent-filter>).)*?</intent-filter>',
    re.S)
found = pat.findall(s)
print('launcher filters found:', len(found))
if len(found) != 1:
    print('--- MANIFEST START ---')
    print(s[:6000])
    sys.exit('Could not find exactly one launcher intent-filter')
s = pat.sub('', s, count=1)

components = '''
        <activity
            android:name="top.niunaijun.blackboxa.vault.LockActivity"
            android:exported="true"
            android:theme="@android:style/Theme.DeviceDefault.NoActionBar">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <activity
            android:name="top.niunaijun.blackboxa.vault.SecurityActivity"
            android:exported="false"
            android:theme="@android:style/Theme.DeviceDefault.NoActionBar" />
        <provider
            android:name="top.niunaijun.blackboxa.vault.GuardProvider"
            android:authorities="${applicationId}.psguard"
            android:exported="false"
            android:initOrder="100" />
    '''
if '</application>' not in s:
    sys.exit('No </application> tag in manifest')
s = s.replace('</application>', components + '</application>', 1)

# app icon: simple lock badge, replaces the engine's icon
icon_dir = 'app/src/main/res/drawable'
os.makedirs(icon_dir, exist_ok=True)
open(icon_dir + '/ps_icon.xml', 'w').write('''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#3E7BFF"
        android:pathData="M54,54m-54,0a54,54 0,1 1,108 0a54,54 0,1 1,-108 0"/>
    <path android:fillColor="#FFFFFF"
        android:pathData="M38,50h32a4,4 0,0 1,4 4v20a4,4 0,0 1,-4 4h-32a4,4 0,0 1,-4 -4v-20a4,4 0,0 1,4 -4z"/>
    <path android:strokeColor="#FFFFFF" android:strokeWidth="5" android:fillColor="#00000000"
        android:pathData="M42,50v-8a12,12 0,0 1,24 0v8"/>
</vector>
''')
app_tag = re.search(r'<application\b[^>]*>', s, re.S)
if app_tag:
    old_tag = app_tag.group(0)
    new_tag = re.sub(r'\s+android:roundIcon="[^"]*"', '', old_tag)
    if re.search(r'android:icon="[^"]*"', new_tag):
        new_tag = re.sub(r'android:icon="[^"]*"', 'android:icon="@drawable/ps_icon"', new_tag)
    else:
        new_tag = new_tag.replace('<application', '<application android:icon="@drawable/ps_icon"', 1)
    s = s.replace(old_tag, new_tag, 1)
    print('icon patched')

s, n = re.subn(r'(<application[^>]*?android:label=")[^"]*(")', r'\g<1>Private Space\g<2>', s, count=1, flags=re.S)
print('label patched:', n)
s = s.replace('android:allowBackup="true"', 'android:allowBackup="false"')
open(mp, 'w', encoding='utf-8').write(s)
print('manifest patched')

# ---- gradle: biometric dependency ----
for gp, dep in (('app/build.gradle', '    implementation "androidx.biometric:biometric:1.1.0"'),
                ('app/build.gradle.kts', '    implementation("androidx.biometric:biometric:1.1.0")')):
    if os.path.exists(gp):
        g = open(gp, encoding='utf-8').read()
        g += '\ndependencies {\n' + dep + '\n}\n'
        if gp.endswith('.gradle'):
            # sign release builds with the debug key so a release APK can be installed
            g += '\nandroid {\n    buildTypes {\n        release {\n            signingConfig signingConfigs.debug\n        }\n    }\n}\n'
        open(gp, 'w', encoding='utf-8').write(g)
        print('gradle patched:', gp)
        break
else:
    sys.exit('No app gradle file found')
