// Render the template with the user's own source clips, in selection order.
import fs from 'node:fs/promises';
import { execFileSync } from 'node:child_process';
import editly from 'editly';
const [template, output, ...sources] = process.argv.slice(2);
const { clips } = JSON.parse(await fs.readFile(template, 'utf8'));
if (sources.length !== clips.length) throw Error('Choose one source per template slot.');
const transitions = {fade:'fade', flash:'fadecolor', zoom:'crosszoom', spin:'swirl', blur:'linearblur'};
const rendered = clips.map(({duration}, i) => {
  const path = sources[i];
  const length = Number(execFileSync('ffprobe',['-v','error','-show_entries','format=duration','-of','csv=p=0',path]));
  if (!(duration > 0 && length >= duration)) throw Error('Source too short at slot '+(i+1));
  const effect = transitions[clips[i+1]?.transition];
  const overlap = effect ? Math.min(0.16, duration/4, clips[i+1].duration/4, length-duration) : 0;
  return {duration:duration+overlap, layers:[{type:'video',path,cutFrom:0,cutTo:duration+overlap}],
    transition:overlap ? {name:effect,duration:overlap} : {duration:0}};
});
await editly({outPath:output,width:360,height:640,fps:25,clips:rendered,defaults:{transition:{duration:0}}});
