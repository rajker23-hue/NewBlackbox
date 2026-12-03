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

BASE_PKG = 'top.niunaijun.blackboxa'
li = s.find('android.intent.category.LAUNCHER')
if li < 0:
    print('--- MANIFEST START ---')
    print(s[:6000])
    sys.exit('No LAUNCHER category found in manifest')
start = s.rfind('<activity', 0, li)
m = re.match(r'<activity(-alias)?\b[^>]*>', s[start:], re.S)
if not m:
    print(s[:6000])
    sys.exit('Could not read the launcher activity tag')
tag = m.group(0)
attr = 'android:targetActivity' if m.group(1) else 'android:name'
nm = re.search(attr + r'\s*=\s*"([^"]+)"', tag)
if not nm:
    print(tag)
    sys.exit('Could not read the launcher activity name')
target = nm.group(1)
if target.startswith('.'):
    target = BASE_PKG + target
elif '.' not in target:
    target = BASE_PKG + '.' + target
print('original launcher activity:', target)
open(os.path.join(DST, 'LauncherTarget.kt'), 'w').write(
    'package top.niunaijun.blackboxa.vault\n\nobject LauncherTarget {\n    const val NAME = "' + target + '"\n}\n')

# remove the LAUNCHER category everywhere; LockActivity becomes the only launcher
s, removed = re.subn(r'<category\s+android:name="android\.intent\.category\.LAUNCHER"\s*/>', '', s)
print('launcher categories removed:', removed)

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
# Set icon / label / allowBackup on <application>. Library manifests (Bcore) may define the
# same attributes, so mark them tools:replace or the manifest merger fails.
app_tag = re.search(r'<application\b[^>]*>', s, re.S)
if not app_tag:
    sys.exit('No <application> tag found')
old_tag = app_tag.group(0)
t = re.sub(r'\s+android:roundIcon="[^"]*"', '', old_tag)

def set_attr(tag, name, value):
    if re.search(name + '="[^"]*"', tag):
        return re.sub(name + '="[^"]*"', name + '="' + value + '"', tag, count=1)
    return tag.replace('<application', '<application ' + name + '="' + value + '"', 1)

t = set_attr(t, 'android:icon', '@drawable/ps_icon')
t = set_attr(t, 'android:label', 'Private Space')
t = set_attr(t, 'android:allowBackup', 'false')

wanted = ['android:icon', 'android:label', 'android:allowBackup']
mrep = re.search(r'tools:replace="([^"]*)"', t)
if mrep:
    have = [x.strip() for x in mrep.group(1).split(',') if x.strip()]
    for w in wanted:
        if w not in have:
            have.append(w)
    t = t.replace(mrep.group(0), 'tools:replace="' + ','.join(have) + '"')
else:
    t = t.replace('<application', '<application tools:replace="' + ','.join(wanted) + '"', 1)
s = s.replace(old_tag, t, 1)
if 'xmlns:tools=' not in s:
    s = s.replace('<manifest', '<manifest xmlns:tools="http://schemas.android.com/tools"', 1)
print('application tag patched')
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
