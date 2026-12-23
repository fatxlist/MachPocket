# SPDX-License-Identifier: MIT
import pathlib,struct,subprocess,sys
data=pathlib.Path("build/Orbit").read_bytes()
def run(blob,*args):
    return subprocess.check_output(sys.argv[1:]+list(args),input=blob,timeout=6).decode()
def mutate(off,value):
    return data[:off]+struct.pack("<I",value)+data[off+4:]
one=run(data)
two=run(data,"4")
assert "ORBIT" in one and "main → 0" in one and one!=two and "main → 0" in two
for sample in [b"",data[:128],data[:-500],mutate(4,7),mutate(36,0xffffffff),data.replace(b"_puts",b"_nope")]:
    assert "main →" not in run(sample)
i=32
commands={}
for _ in range(struct.unpack_from("<I",data,16)[0]):
    c,n=struct.unpack_from("<II",data,i)
    commands[c]=i
    i+=n
assert "Encrypted" in run(mutate(commands[44]+16,1))
assert "main →" not in run(mutate(commands[0x80000028]+8,0))
assert "main →" not in run(mutate(commands[0x80000034]+8,0xffffffff))
assert "UIKit" in run(data.replace(b"libSystem",b"libCustom"))
print("Runner tests passed")
pulse=pathlib.Path("build/Pulse").read_bytes()
result=run(pulse,"x","2","2","3")
frames=result.split("MPUI1\n")[1:]
assert len(frames)==4, result
for frame,(icon,taps) in zip(frames,[("heart","000"),("star","001"),("bolt","002"),("heart","000")]):
    assert frame.startswith(f"I00 {icon}.fill\nL01 Pulse   /   {taps}\nB02 One more\nB03 Reset\n"),frame
assert "No such button" in run(pulse,"x","9")
print("Pulse callbacks passed")
assert "Hello World\n\nmain → 0" in run(pathlib.Path("build/assets/Hello").read_bytes())
linked=pathlib.Path("build/Linked").read_bytes()
lib=pathlib.Path("build/Scale.dylib").read_bytes()
packed=struct.pack("<4sII",b"MPD3",len(linked),len(lib))+linked+lib
assert "main → 42" in run(packed),run(packed)
assert "main →" not in run(packed[:-1])
assert "main →" not in run(linked)
print("Foundation NSLog and local dylib passed")
payload=pathlib.Path("build/payload.bin")
if payload.exists():
    assert payload.read_bytes()==packed
    assert "main → 42" in run(payload.read_bytes())
assert "badText:" in run(pulse.replace(b"setText:",b"badText:"))
assert "_nope" in run(data.replace(b"_puts",b"_nope"))
score=pathlib.Path("build/score.bin").read_bytes()
result=run(score,"x","3","2","2","3","4")
frames=result.split("MPUI1\n")[1:]
assert len(frames)==6,result
for frame,total in zip(frames,[0,0,1,2,1,0]):
    assert f"L00 Score\nL01 {total}\nB02 + 1\n" in frame
    assert ("D" if not total else "B")+"03 − 1" in frame
assert "MPUI1" not in run(score[:-1])
assert "MPUI1" not in run(score.replace(b"__objc_classlist",b"__not_a_class___"))
assert "MPUI1" not in run(score[:8]+struct.pack("<I",9)+score[12:])
assert "_increasX" in run(score.replace(b"_increase",b"_increasX",1))
print("Score class metadata, ARC calls, two library ordinals and UTF-16 passed")
many=pathlib.Path("build/many.bin").read_bytes()
result=run(many)
assert "main → 91" in result,result
assert "main →" not in run(many[:8]+struct.pack("<I",65)+many[12:])
print("13 direct imports and 10 unused frameworks passed")
runtime=pathlib.Path("build/runtime.bin").read_bytes()
result=run(runtime)
assert "main → 42" in result,result
for symbol in (b"__Znwm",b"_swift_slowAlloc",b"_leaf"):
    assert symbol in runtime
    assert "main →" not in run(runtime.replace(symbol, symbol[:-1]+b"X",1))
print("C++ operators, Swift raw allocation, absent weak import and nested dylib passed")
# An optional library alone cannot turn a required symbol into a null pointer.
strong=bytearray(runtime)
base=12+4*struct.unpack_from("<I",strong,8)[0]
pos=base+32
for _ in range(struct.unpack_from("<I",strong,base+16)[0]):
    cmd,length=struct.unpack_from("<II",strong,pos)
    if cmd==0x80000034:
        fix=base+struct.unpack_from("<I",strong,pos+8)[0]
        table,strings,count,fmt=struct.unpack_from("<IIII",strong,fix+8)
        assert fmt==1
        for offset in range(fix+table,fix+table+4*count,4):
            imp=struct.unpack_from("<I",strong,offset)[0]
            if strong.startswith(b"_optional\0",fix+strings+(imp>>9)):
                assert imp&256
                struct.pack_into("<I",strong,offset,imp&~256)
    pos+=length
assert "_optional" in run(strong)
wire=pathlib.Path("build/runtime/Wire").read_bytes()
result=run(wire)
assert "main → 60" in result,result
assert "_JSStringUnknownXX" in run(wire.replace(b"_JSStringGetLength",b"_JSStringUnknownXX"))
print("Swift once, OS profile, nil error and JSString UTF-16/UTF-8 passed")
with open("build/atlas.bin","rb") as atlas:
    result=subprocess.check_output(sys.argv[1:],stdin=atlas,timeout=15).decode()
    assert "Atlas 🌍" in result and "main → 70" in result,result
print("Atlas 40 MiB __TEXT passed")
relay=pathlib.Path("build/relay.bin").read_bytes()
result=run(relay)
assert "Relay / ARM64" in result and "main → 80" in result,result
assert "_sqlite3_opXX" in run(relay.replace(b"_sqlite3_open",b"_sqlite3_opXX"))
print("Relay systems, parallel once and 160 MiB sparse data passed")
prism=pathlib.Path("build/runtime/Prism").read_bytes()
result=run(prism)
assert "Prism" in result and "main → 90" in result,result
assert "_CMTimeFaux" in run(prism.replace(b"_CMTimeMake\0",b"_CMTimeFaux\0"))
print("Prism time, contiguous buffer and synchronous Swift ABI checks passed")
gl=pathlib.Path("build/runtime/PrismGL").read_bytes()
result=run(gl)
assert "Graphics: CPU RGBA8" in result and "main → 91" in result,result
assert "_glReadPixBAD" in run(gl.replace(b"_glReadPixels",b"_glReadPixBAD"))
print("PrismGL ARM64 CPU pixel readback and unsupported import passed")

# Separate worker processes, including a cold restart without a close event.
import os,tempfile
with tempfile.TemporaryDirectory() as folder:
    state=pathlib.Path(folder)/"store"
    def keep(*events):
        return subprocess.check_output(sys.argv[1:]+["",*events],input=pathlib.Path("build/runtime/Keep").read_bytes(),
            env=dict(os.environ,KEEP_STATE=str(state)),timeout=6).decode()
    first=keep("4","p","r","q")
    assert "Saved taps: 0" in first and "File: 1" in first and "First launch" in first,first
    assert "Background" in first and "Resumed" in first and "Window closed." in first,first
    assert state.stat().st_size==10752
    second=keep("4")
    assert "Saved taps: 1\nL01 File: 1" in second and "Closed normally" in second,second
    assert "Saved taps: 2\nL01 File: 2" in keep()
    state.write_bytes(b'X'*10752)
    try: keep()
    except subprocess.CalledProcessError as e: assert e.returncode==2
    else: raise AssertionError("invalid guest storage accepted")
print("Keep launch, pause, resume, close, saved preferences and file passed")

with tempfile.TemporaryDirectory() as folder:
    def memo(*events):
        return subprocess.check_output(sys.argv[1:]+["",*events],input=pathlib.Path("build/runtime/Memo").read_bytes(),
            env=dict(os.environ,KEEP_STATE=folder+"/memo"),timeout=6).decode()
    saved=memo("3Привет 🚀!","p","r","q")
    assert "L02 Saved! 10" in saved and "Window closed." in saved,saved
    reopened=memo("4")
    assert "T01 Type a note\tПривет 🚀!\nL02 Restored" in reopened and "L02 Saved 0" in reopened,reopened
    assert "L02 Ready" in memo()
    assert "L02 Saved 255" in memo("3"+"x"*255)
print("Memo controller inheritance, super, UTF-8 input, UTF-16 length and restore passed")
