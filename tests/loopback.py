"""Java to Windows enrollment, UI and restart test. Only synthetic data on loopback."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile

root=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(root))
import build
public=hasattr(build,'java_bin')
java=build.java_bin() if public else build.JAVA
out=(root/'dist' if public else build.OBJ)/'test-ui'
out.mkdir(exist_ok=True,parents=True)
csc=Path(os.environ['SystemRoot'])/'Microsoft.NET/Framework64/v4.0.30319/csc.exe'

def main(d):
    qr=d/'QRCoder.dll'
    if public:
        with ZipFile(build.fetch('qrcoder.nupkg')) as lib:qr.write_bytes(lib.read('lib/net40/QRCoder.dll'))
    else:shutil.copyfile(build.QR,qr)
    def run(*args):subprocess.run(list(map(str,args)),cwd=d,check=True)
    (d/'programs.txt').write_text('disable|browser\n',encoding='utf8')
    (d/'network.txt').write_text('10.23.45.67\nfixture\n',encoding='utf8')
    source=(root/'windows/JarvisPC.cs').read_text(encoding='utf8')
    def swap(a,b,text):
        nonlocal source
        source=source[:source.index(a)]+text+'\n'+source[source.index(b,source.index(a)):]
    swap('static readonly string folderPath', 'readonly System.Windows.Forms.Timer retry',
         'static readonly string folderPath=Directory.GetCurrentDirectory();')
    swap('IPAddress MaskFor(', 'public static bool SameNetwork(','''static IPAddress MaskFor(IPAddress ip){return IPAddress.Parse("255.255.255.0");}''')
    swap('string Adapter(', '[DllImport("kernel32.dll"', '''static string Adapter(IPAddress ip){return "fixture";}
        void RefreshAddresses(){ips.Items.Clear();ips.Items.Add("10.23.45.67");ips.SelectedIndex=0;}''')
    source=re.sub(r'new IPEndPoint\(ip,\s*4517[23]\)', 'new IPEndPoint(IPAddress.Loopback,0)',source)
    source=re.sub(r'Serve\(ip,\s*mask, udp\)', 'Serve(IPAddress.Loopback,mask, udp)',source)
    source=re.sub(r'PairCode\.ForAddress\([^;]+;', '"'+('JRR1' if public else 'JRV1')+'|10.23.45.67|10.23.45.255|02:00:00:00:00:01|"+key;',source)
    source=source.replace('"shutdown.exe"','"forbidden-test-executable.invalid"')
    source=source.replace('SignIn.Migrate(StartupName)', 'false')
    source=source.replace('            Activate();', '            if (!SimulatedFocus) Activate();')
    assert 'IPAddress.Loopback,0' in source and 'Serve(IPAddress.Loopback,mask, udp)' in source and 'shutdown.exe' not in source and 'PairCode.ForAddress' not in source and 'LocalApplicationData' not in source
    (d/'Isolated.cs').write_text(source,encoding='utf8')
    run(csc,'/nologo','/codepage:65001','/r:System.Management.dll','/r:System.Net.Http.dll','/r:System.Security.dll','/r:System.Web.Extensions.dll','/r:Microsoft.CSharp.dll','/r:QRCoder.dll','/resource:QRCoder.dll,QRCoder.dll',
        f"/resource:{root/'windows/Jarvis.ico'},Jarvis.ico",'/target:exe','/main:Loopback','/out:Loopback.exe',root/'tests/Loopback.cs',d/'Isolated.cs',*[f for f in (root/'windows').glob('*.cs') if f.name!='JarvisPC.cs'])
    link=(root/'android/src/Link.java').read_text(encoding='utf8')
    package=link.split(';')[0].split()[-1]
    link=re.sub(r's\.connect\(local\(ip\),\s*4517[23]\);','s.connect(InetAddress.getByName("127.0.0.1"),Integer.getInteger("port"));',link)
    # Keep the actual client's timeouts. Showing a cold WinForms window on a
    # loaded machine can take longer than the previous 800 ms test override.
    link=link.replace('"[A-F0-9]{64}"','"[A-F0-9]{64}|[A-F0-9]{20}"')
    assert 'Integer.getInteger' in link
    (d/'Link.java').write_text(link,encoding='utf8')
    cp=str(d)+os.pathsep+str(build.fetch('android-json.jar'))
    src = root/'android/src'
    vault = (src/'CloudPrefs.java').read_text(encoding='utf8')
    # Use the JDK crypto provider and an in-memory keystore, preserving the real
    # profile storage, AAD, dirty flags and sync transactions in this fixture.
    vault = vault.replace('import java.security.KeyStore;', 'import fixture.KeyStore;')
    vault = vault.replace('import javax.crypto.KeyGenerator;', 'import fixture.KeyGenerator;')
    (d/'CloudPrefs.java').write_text(vault,encoding='utf8')
    run(java/'javac.exe','--release',8,'-encoding','UTF-8','-cp',cp,'-d',d,d/'Link.java',
        d/'CloudPrefs.java',src/'PcAction.java',src/'Brain.java',src/'Provider.java',src/'ProfileSync.java',
        *sorted((root/'tests/sync').glob('*.java')),root/'tests/Loopback.java')
    if public:
        zxing=build.fetch('zxing.jar')
        run(java/'javac.exe','--release',8,'-encoding','UTF-8','-cp',str(d)+os.pathsep+str(zxing),'-d',d,root/'android/src/Commands.java',root/'tests/TestJarvis.java')
    voice = os.getenv('JARVIS_TEST_VOICE_PYTHON')
    for mode in ('first','restart','revoked'):
        with subprocess.Popen([str(d/'Loopback.exe'),mode],stdin=subprocess.PIPE,stdout=subprocess.PIPE,cwd=d,creationflags=subprocess.CREATE_NO_WINDOW) as pc:
            worker = None
            try:
                port=int(pc.stdout.readline().strip())
                with subprocess.Popen([str(java/'java.exe'),'-Dport='+str(port), '-Dvoice='+str(bool(voice)).lower(),'-cp',cp,package+'.Loopback',mode],cwd=d,stdin=subprocess.PIPE,stdout=subprocess.PIPE) as phone:
                    for line in phone.stdout:
                        pc.stdin.write(line)
                        pc.stdin.flush()
                        reply = pc.stdout.readline()
                        if not reply:
                            phone.stdin.close()
                            raise RuntimeError('PC test exited early')
                        if line.strip() == b'voice' and voice:
                            worker = subprocess.Popen([voice, '-I', '-u', str(root/'voice/live_voice.py')], cwd=d)
                        phone.stdin.write(reply)
                        phone.stdin.flush()
                    if phone.wait(timeout=5):raise RuntimeError('Phone test failed: '+mode)
            finally:
                pc.communicate(b'quit\n',timeout=6)
                if worker:
                    worker.wait(timeout=12)
                    shutil.copyfile(d/'live.pcm',out/'live.pcm')
                    print('Qwen3 voice delivered to the paired client',flush=True)
            assert pc.returncode==0
        for item in d.glob('pc-*.png'):shutil.copyfile(item,out/item.name)
        assert (d/'pc-hidden.png').read_bytes()==(d/'pc-preview.png').read_bytes()
        assert (d/'pc-open.png').read_bytes()!=(d/'pc-preview.png').read_bytes()
        if public:
            shutil.copyfile(d/'pc-open.png',d/'qr-fixture.png')
            shutil.copyfile(d/'pc-hidden.png',d/'qr-cover.png')
            run(java/'java.exe','-cp',str(d)+os.pathsep+str(zxing),package+'.TestJarvis','qr','random')
        encrypted=(d/'devices.bin').read_bytes()
        assert all(token not in encrypted for token in (d/'test-tokens.txt').read_bytes().splitlines())
        assert b"secret-fixture" not in (d/"provider.bin").read_bytes()
        print(mode,'passed',flush=True)

if __name__=='__main__':
    with tempfile.TemporaryDirectory() as tmp:main(Path(tmp))
