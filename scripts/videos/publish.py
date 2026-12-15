"""Scan the public Slashcure feed. No Git credentials or publishing calls here."""
import argparse
from datetime import datetime,timezone
import hashlib
import json
from pathlib import Path
import subprocess
import build
import sources
from discover import queue,FEED,HERE
from policy import choose,profile_page,providers,complete
from sources import Hold

ROOT=build.ROOT

def process(raw,stamp,write=False):
    entries=sources.feed_details(raw)
    directory=json.loads((ROOT/'assets/directory.json').read_text())
    candidates=queue(raw,build.pages,directory)
    known=providers(directory,build.pages,{url.removeprefix(build.BASE) for url in build.SITEMAP_URLS})
    waiting=[]
    new=[]
    covers={}
    hashes={hashlib.sha256(f.read_bytes()).digest() for f in build.ASSETS.glob('*.jpg')}
    ids=set()
    for record in candidates:
        video=record['draft']['videos'][0]
        vid=video['id']
        item=entries[vid]
        try:
            if video['date']>stamp: raise Hold('Upcoming video')
            if not item['title'] or item['title']!=record['draft']['title']: raise Hold('Ambiguous video entry')
            selected=choose(item['title'],item['body'],known)
            if 'provider' in selected:
                proof=sources.verify_profile(selected['provider'])
                page=profile_page(selected,proof)
            else:
                page=selected
            sources.player(vid,item['title'])
            image=sources.thumbnail(vid,item['short'])
            digest=hashlib.sha256(image).digest()
            if digest in hashes: raise Hold('Identical thumbnail, check for a repost')
            video['jpeg']=True
            page=complete(page,video,item['short'],build.pages+new)
            if (ROOT/'videos'/page['slug']).exists() or (build.ASSETS/(vid+'.jpg')).exists():
                raise Hold('Path already exists')
            if vid in ids or any(other['slug']==page['slug'] for other in new):
                raise Hold('Repeated video or slug')
            ids.add(vid)
            hashes.add(digest)
            covers[vid]=image
            new.append(page)
        except Hold as error:
            record['reason']=str(error)
            waiting.append(record)
        except (ValueError,OSError) as error:
            record['reason']='Metadata unavailable: '+type(error).__name__
            waiting.append(record)
    if write and new:
        for vid,image in covers.items():
            with (build.ASSETS/(vid+'.jpg')).open('xb') as file:
                file.write(image)
        build.pages[:0]=new
        build.check()
        (HERE/'catalog.json').write_text(json.dumps(build.pages,ensure_ascii=False,indent=2)+'\n')
        build.rebuild(stamp)
    return waiting,new,len(entries)-len(candidates)

def git(*args):
    return subprocess.check_output(['git',*args],cwd=ROOT,text=True)

def stage(new):
    # Fail closed on unexpected writes, including existing-directory edits.
    allowed={'ai-map.json','llms-full.txt','assets/site.js','sitemap.xml','video-sitemap.xml',
             'videos/index.html','scripts/videos/catalog.json'}
    allowed.update('assets/videos/'+p['videos'][0]['id']+'.jpg' for p in new)
    allowed.update(build.path(p)[1:]+'index.html' for p in build.pages)
    modified=set(git('diff','--name-only','HEAD').splitlines())
    untracked=set(git('ls-files','--others','--exclude-standard').splitlines())
    expected_new={'assets/videos/'+p['videos'][0]['id']+'.jpg' for p in new}
    expected_new.update(build.path(p)[1:]+'index.html' for p in new)
    if (modified-allowed or untracked!=expected_new or git('diff','--diff-filter=D','--name-only','HEAD')
            or not {'scripts/videos/catalog.json','video-sitemap.xml','sitemap.xml','videos/index.html'}<=modified):
        raise RuntimeError('Unexpected diff. Leaving the branch untouched.')
    git('add','--',*sorted(modified|untracked))
    git('diff','--cached','--check')

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--report',required=True,type=Path)
    parser.add_argument('--stage',action='store_true')
    args=parser.parse_args()
    if args.report.resolve().is_relative_to(ROOT):
        raise ValueError('Keep the review report outside the website')
    if args.stage and git('status','--porcelain'):
        raise RuntimeError('Expected a clean checkout')
    raw=sources.request(FEED)[1]
    waiting,new,skipped=process(raw,datetime.now(timezone.utc).date().isoformat(),args.stage)
    report={'known':skipped,'eligible':[{'url':build.BASE+build.path(p),'id':p['videos'][0]['id']} for p in new],
            'pending':waiting}
    args.report.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
    print(f'Known uploads: {skipped}. Eligible: {len(new)}. Pending review: {len(waiting)}.')
    if args.stage and new: stage(new)

if __name__=='__main__': main()
