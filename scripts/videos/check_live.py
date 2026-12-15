"""Read-only release checks for the live public SlashPromo gallery."""
from concurrent.futures import ThreadPoolExecutor
from urllib.request import urlopen, Request
import time
from build import BASE, pages, path, embed, cover

def probe(task):
    route, checks = task
    try:
        req=Request(BASE+route, headers={'User-Agent':'SlashPromo Gallery verification/1.0','Cache-Control':'no-cache'})
        with urlopen(req,timeout=12) as response:
            data=response.read(2_000_000)
            if response.status!=200 or response.geturl()!=BASE+route:
                raise ValueError('unexpected response or redirect')
            if not all((x.encode() if isinstance(x,str) else x) in data for x in checks):
                raise ValueError('expected gallery content missing')
        print('Verified',route)
    except (OSError, ValueError) as error:
        print('Waiting for',route,str(error)[:120])
        return task

if __name__=='__main__':
    pending=[('/', ['href="/videos/"']),('/videos/', ['id="browse"']+[path(p)+'#faq-1' for p in pages]),
             ('/robots.txt',[BASE+'/video-sitemap.xml']),
             ('/video-sitemap.xml',[embed(p['videos'][0]) for p in pages]),
             ('/sitemap.xml',[BASE+path(p) for p in pages]),
             ('/assets/videos/gallery.js',['videoSearch','data-copy']),('/assets/videos/gallery.css',['.shorts','.question-index'])]
    for p in pages:
        pending.append((path(p),[BASE+path(p),'VideoObject',embed(p['videos'][0]),p['profile'],'id="faq-2"','acceptedAnswer','lang="ur"']))
        pending.extend((cover(v),[b'\xff\xd8\xff' if v.get('jpeg') else b'ftypavif']) for v in p['videos'])
    total=len(pending)
    for delay in (25,15,20,30,40,50):
        time.sleep(delay)
        with ThreadPoolExecutor(max_workers=4) as pool:
            pending=[retry for retry in pool.map(probe,pending) if retry]
        if not pending: break
    print(total-len(pending),'of',total,'public URLs verified.')
    if pending: raise SystemExit('Check public URLs: '+', '.join(x[0] for x in pending))
