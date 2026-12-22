"""Run the standalone distribution without a JDK or compiler on PATH."""
import base64
import os
from pathlib import Path
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
DIST = Path(sys.argv[1]).resolve() if len(sys.argv)>1 else ROOT/'target/LemonNative'
EXE = 'lemon.exe' if os.name == 'nt' else 'lemon'

def invoke(*args, stdin=b'', fail=False):
    env = {k:v for k,v in os.environ.items() if k not in ('JAVA_HOME','CLASSPATH','JDK_HOME')}
    env['PATH'] = ''
    proc = subprocess.run(args, input=stdin, capture_output=True, timeout=60, env=env)
    if (proc.returncode != 0) != fail:
        raise AssertionError((args,proc.returncode,proc.stderr[:300]))
    return proc.stdout

def test():
    exe = DIST/EXE
    count = 0
    for line in (ROOT/'examples/example-output-manifest.tsv').read_text().splitlines():
        if not line or line.startswith('#'):
            continue
        name, data = line.split('\t')
        expected = base64.b64decode(data).replace(b'\r\n',b'\n')
        actual = invoke(exe,'run',ROOT/'examples'/(name+'.lemon'))
        if expected != actual:
            raise AssertionError((name,expected[:200],actual[:200]))
        count += 1
    print(count,'manifest outputs matched')
    with tempfile.TemporaryDirectory(dir=ROOT/'target') as tmp:
        work = Path(tmp)
        src = work/'Test.lemon'
        src.write_text('class Test{void main(){int n=readInt();String s=readLine();printf("%d %s",n,s);}}')
        code = work/'Test.lbc'
        invoke(exe,'build',src,code)
        assert invoke(exe,'exec',code,stdin=b'42\nhello world\n')==b'42 hello world'
        invoke(exe,'build',src,code,fail=True)
        for body in ('int x=false;', 'int a[1];a[1]=7;', 'int x=1/0;', 'String s=std.file.readText("other");'):
            src.write_text('class Test{void main(){'+body+'}}')
            invoke(exe,'run',src,fail=True)
        for ins in ('Jmp missing','Mov -100, #1','Pop -1','BadOpcode'):
            code.write_text('.version 1\n.func main 0 1 VOID\n'+ins+'\nRet\n.end\n')
            invoke(exe,'exec',code,fail=True)
        for generation in (1,2):
            dest=work/str(generation)
            dest.mkdir()
            (dest/EXE).write_bytes(exe.read_bytes())
            (dest/EXE).chmod(0o755)
            for component,name in [('front','GenerateIR'),('back','EmitLbc')]:
                result=dest/(component+'.lbc')
                invoke(exe,'build',ROOT/'studio-native'/(name+'.lemon'),result)
                assert result.read_bytes()==(DIST/result.name).read_bytes(), (generation,name)
            exe=dest/EXE
            print('generation',generation,'identical')
        assert invoke(exe,'run',ROOT/'examples/Fib.lemon').count(b'144')==2
        print('native verification passed')
if __name__=='__main__':
    test()
