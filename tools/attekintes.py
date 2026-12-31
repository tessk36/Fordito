import sys,re,litert_lm
src=open("app/src/main/java/hu/orajegyzet/ai/GemmaEngine.kt",encoding="utf-8").read()
system="".join(re.findall(r'"((?:[^"\\]|\\.)*)"',re.search(r'const val SYSTEM_INSTRUCTION =(.*?)\n\n',src,re.S).group(1)))
t=open("README.md",encoding="utf-8").read(); parts=[t[i:i+800] for i in range(0,len(t),800)][:51]
left=7000-1600; rest=parts[2:]; each=max(100,min(600,left//max(1,len(rest))))
body="\n".join([p.replace("\n"," ") for p in parts[:2]]+[p[:each].replace("\n"," ") for p in rest])
P="Egy dokumentum elejét és a többi részének a kezdetét kapod. Írd le röviden, miről szól: egy mondat az egészről, utána legfeljebb 6 pont a fő témákról, a szövegben szereplő szavakkal. Csak azt írd, ami itt olvasható; ne értékeld, és számot csak pontosan vegyél át.\n\nCím: README\n\n"+body+"\n\nKérdés: mi van benne?"
print("### att",len(P))
with litert_lm.Engine(sys.argv[1],backend=litert_lm.Backend.CPU(),max_num_tokens=8192,enable_ynnpack=False) as e:
    with e.create_conversation(system_message=system,max_output_tokens=600,sampler_config=litert_lm.SamplerConfig(seed=3,top_k=10,top_p=0.9,temperature=0.1)) as k:
        for l in k.send_message(P)["content"][0]["text"].splitlines(): print("V",l)
