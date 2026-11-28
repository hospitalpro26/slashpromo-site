// Development-only acquisition. Never promotes candidate images to clinical approval.
import {readFile,writeFile,mkdir,rename} from 'node:fs/promises';
import {createHash} from 'node:crypto';
const root=new URL('../',import.meta.url);
const manifest=JSON.parse(await readFile(new URL('docs/slashview-xray-source-candidates.json',root),'utf8'));
const dir=new URL('xray-review/',root);
await mkdir(dir,{recursive:true});
const report=[];
const headers={'User-Agent':'Slashview-Educational-Radiograph-Review/1.0 (https://slashpromo.com/)'};
const hash=b=>createHash('sha256').update(b).digest('hex');
for(const candidate of manifest.sources){
  try{
    if(!/^SV-TOACS-XR-\d{3}$/.test(candidate.stationId))throw Error('Invalid station ID');
    if(candidate.directImage){
      const approved={
        'SV-TOACS-XR-013':{url:'https://media.springernature.com/lw685/springer-static/image/art%3A10.1007%2Fs44326-024-00024-z/MediaObjects/44326_2024_24_Fig1_HTML.jpg',source:'https://link.springer.com/article/10.1007/s44326-024-00024-z',author:'Giovanni Mancò et al.',license:'CC BY 4.0',licenseUrl:'https://creativecommons.org/licenses/by/4.0/',note:'Figure 1 composite; extract panel B at adequate resolution and disclose crop before release.'},
        'SV-TOACS-XR-019':{url:'https://wwwn.cdc.gov/phil///PHIL_Images/15916/15916_lores.jpg',source:'https://wwwn.cdc.gov/phil/Details.aspx?pid=15916',author:'CDC / Dr. Thomas Hooten',license:'Public domain',licenseUrl:'https://wwwn.cdc.gov/phil/Details.aspx?pid=15916',note:'CDC PHIL 15916; AP postoperative film. Credit CDC as free source.'}
      }[candidate.stationId];
      if(!approved || candidate.source!==approved.source || candidate.directImage!==approved.url)throw Error('Unapproved direct source');
      const response=await fetch(approved.url,{headers,signal:AbortSignal.timeout(60000),redirect:'error'});
      if(!response.ok)throw Error('Direct image HTTP '+response.status);
      const bytes=Buffer.from(await response.arrayBuffer());
      if(bytes.length<1024||bytes.length>25000000||bytes[0]!==255||bytes[1]!==216)throw Error('Invalid JPEG');
      const file=candidate.stationId+'.jpg';
      await writeFile(new URL(file+'.part',dir),bytes);
      await rename(new URL(file+'.part',dir),new URL(file,dir));
      report.push({...candidate,file,authorHtml:approved.author,license:approved.license,licenseUrl:approved.licenseUrl,originalUrl:approved.url,bytes:bytes.length,sha256:hash(bytes),note:approved.note,status:'downloaded_pending_visual_and_clinical_review'});
      continue;
    }
    const page=new URL(candidate.source);
    if(page.origin!=='https://commons.wikimedia.org'||!page.pathname.startsWith('/wiki/File:'))throw Error('Invalid source page');
    const api=new URL('https://commons.wikimedia.org/w/api.php');
    api.search=new URLSearchParams({action:'query',format:'json',formatversion:'2',titles:decodeURIComponent(page.pathname.slice(6)),prop:'imageinfo',iiprop:'url|size|mime|extmetadata',redirects:'1'}).toString();
    const response=await fetch(api,{headers,signal:AbortSignal.timeout(45000)});
    if(!response.ok)throw Error('Metadata HTTP '+response.status);
    const info=(await response.json()).query?.pages?.[0]?.imageinfo?.[0];
    if(!info)throw Error('Missing original image metadata');
    const meta=info.extmetadata??{};
    const license=meta.LicenseShortName?.value??'';
    const author=meta.Artist?.value??'';
    const licenseUrl=meta.LicenseUrl?.value??'';
    if(!/^(CC BY(?:-SA)? [1-4]\.0|CC0|Public domain)$/i.test(license)||!author)throw Error('Licence or author needs manual review: '+license);
    const url=new URL(info.url);
    if(url.origin!=='https://upload.wikimedia.org')throw Error('Unexpected image origin');
    const ext={'image/jpeg':'jpg','image/png':'png','image/webp':'webp'}[info.mime];
    if(!ext||info.size>25000000||info.width<400||info.height<400)throw Error('Unsupported image format, size or resolution');
    const image=await fetch(url,{headers,signal:AbortSignal.timeout(60000),redirect:'error'});
    if(!image.ok)throw Error('Image HTTP '+image.status);
    const bytes=Buffer.from(await image.arrayBuffer());
    const signature=ext==='jpg'?bytes[0]===255&&bytes[1]===216:ext==='png'?bytes.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10])):bytes.toString('ascii',0,4)==='RIFF'&&bytes.toString('ascii',8,12)==='WEBP';
    if(bytes.length!==info.size||!signature)throw Error('Image size or signature mismatch');
    const file=candidate.stationId+'.'+ext;
    await writeFile(new URL(file+'.part',dir),bytes);
    await rename(new URL(file+'.part',dir),new URL(file,dir));
    report.push({...candidate,file,authorHtml:author,license,licenseUrl,originalUrl:info.url,bytes:bytes.length,sha256:hash(bytes),width:info.width,height:info.height,status:'downloaded_pending_visual_and_clinical_review'});
  }catch(error){report.push({...candidate,status:'blocked',error:error.message});}
  await new Promise(r=>setTimeout(r,1500));
}
await writeFile(new URL('review-report.json',dir),JSON.stringify(report,null,2)+'\n');
console.log('Downloaded '+report.filter(r=>r.file).length+' of '+report.length+' candidates. Clinical approval still required.');
if(report.some(r=>r.status==='blocked'))process.exitCode=1;
