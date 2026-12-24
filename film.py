import os,subprocess
os.makedirs('out',exist_ok=True)
# Sintel (c) Blender Foundation, CC BY 3.0
U=['https://download.blender.org/demo/movies/Sintel.2010.1080p.mkv','https://ftp.nluug.nl/pub/graphics/blender/demo/movies/Sintel.2010.1080p.mkv','https://ftp.halifax.rwth-aachen.de/blender/demo/movies/Sintel.2010.1080p.mkv','https://mirrors.dotsrc.org/blender/demo/movies/Sintel.2010.1080p.mkv','https://archive.org/download/Sintel/sintel-2048-stereo.mp4','https://archive.org/download/Sintel/sintel-2048-stereo_512kb.mp4','https://media.w3.org/2010/05/sintel/movie_hd.mp4','https://media.w3.org/2010/05/sintel/trailer_hd.mp4']
for u in U:
    r=subprocess.run(['ffprobe','-v','error','-show_entries','format=duration:stream=width,height,codec_name','-of','csv=p=0',u],capture_output=True,text=True,timeout=90);print(u,r.stdout.split(),r.stderr[:120],flush=True)
    if r.returncode:continue
    ok=0
    for i,(a,d) in enumerate(((100,85),(185,93),(456,44),(640,40))):
        try:
            subprocess.run(['ffmpeg','-v','error','-y','-ss',str(a),'-i',u,'-t',str(d),'-an','-vf','scale=-2:min(ih\\,1080)','-r','24','-c:v','libx264','-preset','medium','-crf','18','-pix_fmt','yuv420p','out/film%d.mp4'%i],check=True,timeout=700);z=os.path.getsize('out/film%d.mp4'%i);print('film',i,z,flush=True);ok+=z>1e6
        except Exception as e:print('ERR',str(e)[:150])
    if ok:break
