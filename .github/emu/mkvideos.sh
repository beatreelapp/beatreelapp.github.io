# 12 moving shots of 2 s with a changing tone, and a short second video
S="testsrc2=s=640x360:r=30 mandelbrot=s=640x360:r=30 gradients=s=640x360:r=30:c0=red:c1=blue:speed=0.05 testsrc2=s=320x180:r=30 smptehdbars=s=640x360:r=30 gradients=s=640x360:r=30:c0=white:c1=teal:speed=0.05 gradients=s=640x360:r=30:c0=orange:c1=green:speed=0.04 testsrc=s=640x360:r=30 rgbtestsrc=s=640x360:r=30 gradients=s=640x360:r=30:c0=purple:c1=yellow:speed=0.06 yuvtestsrc=s=640x360:r=30 pal75bars=s=640x360:r=30"
i=0; : > l.txt
for s in $S; do i=$((i+1)); ffmpeg -loglevel error -y -f lavfi -i "$s" -f lavfi -i "color=white:s=60x60:r=30" -t 2 -filter_complex "[0:v]scale=640:360,setsar=1[a];[a][1:v]overlay=x='mod(t*270,580)':y=$((i*22)):shortest=0,format=yuv420p" -c:v libx264 -preset veryfast -r 30 e$i.mp4 && echo "file 'e$i.mp4'" >> l.txt; done
ffmpeg -loglevel error -y -f concat -safe 0 -i l.txt -f lavfi -i "sine=f=440:d=24" -c:v libx264 -preset veryfast -r 30 -c:a aac -shortest ec.mp4
ffmpeg -loglevel error -y -f lavfi -i testsrc2=s=360x640:r=30:d=6 -f lavfi -i "sine=f=700:d=6" -vf hue=h=90,format=yuv420p -c:v libx264 -preset veryfast -c:a aac -shortest ec2.mp4
# 14 shots with a blow at a known time each, for the smart edit
python3 .github/emu/mkfilm.py ec3.mp4
