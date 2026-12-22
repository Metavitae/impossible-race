# Opening narration, directed by mood (founder Dec 21): Suns & peoples = soft, humane; wars = severe; the bargain & GP = assertive; Star Captain to the end = pride.
import numpy as np, soundfile as sf, os, subprocess
from kokoro_onnx import Kokoro
M=os.path.expanduser("~/.venvs/kokoro/models"); K=Kokoro(f"{M}/kokoro-v1.0.int8.onnx", f"{M}/voices-v1.0.bin")
onyx=K.get_voice_style("am_onyx"); mich=K.get_voice_style("am_michael")
warm=0.7*onyx+0.3*mich; proud=0.85*onyx+0.15*mich
# section: voice, pitch, ffmpeg colour, loudness, lines (text, speed, pause after)
S=[("soft",warm,0.96,"lowshelf=f=160:g=2,highshelf=f=5000:g=-3,acompressor=threshold=-24dB:ratio=2:attack=15:release=300,aecho=0.8:0.6:70|130:0.18|0.10",-18.5,
    [("Six Suns... gave life to six peoples.",0.82,0.6),("And bound each one... to its light.",0.80,1.0),("The peoples learned their Suns.",0.84,0.7)]),
   ("severe",onyx,0.91,"lowshelf=f=120:g=4,highshelf=f=4500:g=-4,acompressor=threshold=-22dB:ratio=4:attack=5:release=150,aecho=0.8:0.75:80|150|230:0.25|0.16|0.09",-16.5,
    [("Then learned to fight... over them.",0.76,1.1),("The wars were long.",0.74,0.75),("And ended nothing.",0.70,1.4)]),
   ("assertive",onyx,0.94,"lowshelf=f=140:g=3,highshelf=f=6000:g=-1,acompressor=threshold=-20dB:ratio=3:attack=6:release=150,aecho=0.8:0.6:50|90:0.14|0.07",-15.5,
    [("So the rivals made a bargain.",0.90,0.45),("They would race, instead.",0.86,0.9),("Every old anger poured into ships.",0.90,0.35),
     ("And into pilots... like you.",0.84,0.95),("Five hundred and one years on, the Grand Prix still stands.",0.90,0.55),("And one title is prized above all.",0.86,0.9)]),
   ("pride",proud,0.97,"lowshelf=f=140:g=3,highshelf=f=7000:g=1,acompressor=threshold=-20dB:ratio=2.5:attack=8:release=250,aecho=0.8:0.8:90|170|260:0.26|0.18|0.11",-14.5,
    [("The Star Captain.",0.74,1.3),("This... is the Six Suns Grand Prix!",0.80,2.0)])]
parts=[]
for name,v,P,fx,lufs,lines in S:
    out=[]; sr=24000
    for t,sp,p in lines:
        a,sr=K.create(t, voice=v, speed=sp/P, lang="en-us"); out+=[a, np.zeros(int(sr*p*P),dtype=a.dtype)]
    sf.write(f"s_{name}.wav", np.concatenate(out), sr)
    subprocess.run(["ffmpeg","-nostdin","-loglevel","error","-y","-i",f"s_{name}.wav","-af",f"asetrate=24000*{P},aresample=24000,{fx},loudnorm=I={lufs}:TP=-1.5","-ar","24000",f"p_{name}.wav"],check=True)
    parts.append(f"p_{name}.wav")
open("parts.txt","w").write("".join(f"file '{p}'\n" for p in parts))
subprocess.run(["ffmpeg","-nostdin","-loglevel","error","-y","-f","concat","-safe","0","-i","parts.txt","-ar","24000","d300b.wav"],check=True)
