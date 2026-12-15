"""Only read the public channel feed. Produce draft records outside the site tree."""
from datetime import datetime
from pathlib import Path
from urllib.request import Request,urlopen
import sys,re,json,time,unicodedata,xml.etree.ElementTree as ET
from urllib.error import URLError

HERE=Path(__file__).resolve().parent
CHANNEL='UCYN2s3ltnpCvteP1AlgwO5A'
FEED='https://www.youtube.com/feeds/videos.xml?channel_id='+CHANNEL
NS={'a':'http://www.w3.org/2005/Atom','yt':'http://www.youtube.com/xml/schemas/2015'}
def clean(t):
    t=unicodedata.normalize('NFKD',t.lower())
    t=re.sub(r'\b(?:dr|doctor|prof|professor|the|mr|ms)\b',' ',t)
    return ' '.join(re.findall(r'\w+',t))

def queue(raw,catalog,directory):
    if len(raw)>2_000_000 or b'<!DOCTYPE' in raw.upper(): raise ValueError('Unsafe feed')
    feed=ET.fromstring(raw)
    if feed.findtext('yt:channelId','',NS) not in {CHANNEL,CHANNEL[2:]}: raise ValueError('Unexpected channel')
    entries=feed.findall('a:entry',NS)
    if not entries: raise ValueError('No uploads returned. Check the public feed.')
    known={clip['id'] for p in catalog for clip in p['videos']}
    providers={item['externalProfile']:item['name'] for kind in ('doctors','hospitals') for item in directory[kind]
               if (item.get('externalProfile') or '').startswith('https://slashcure.com/')}
    for item in catalog:
        if item['profile'] and item['category'] in ['Doctors','Hospitals']:
            providers[item['profile']]=item['title']
    results=[]
    for entry in entries:
        if entry.findtext('yt:channelId','',NS)!=CHANNEL: raise ValueError('Wrong upload owner')
        vid=entry.findtext('yt:videoId','',NS)
        if not re.fullmatch(r'[a-zA-Z0-9_-]{11}',vid): raise ValueError('Invalid video ID')
        if vid in known: continue
        known.add(vid)
        title=entry.findtext('a:title','',NS).strip()
        published=datetime.fromisoformat(entry.findtext('a:published','',NS).replace('Z','+00:00'))
        matches=[u for u,name in providers.items() if len(clean(name).split())>=2 and ' '+clean(name)+' ' in ' '+clean(title)+' ']
        if len(matches)==1 and '/hospitals/' in matches[0]: kind='Hospitals'
        elif len(matches)==1: kind='Doctors'
        elif re.search('join|register|registration|tutorial',title,re.I): kind='Tutorials'
        else: kind=''
        # No public HTML or repository mutations. Names and cities are only suggestions.
        results.append({'status':'pending review','youtube':'https://www.youtube.com/watch?v='+vid,'profileSuggestions':matches,
            'draft':{'slug':'-'.join(re.findall('[a-z0-9]+',title.lower()))[:55].rstrip('-')+'-'+vid.lower().strip('-_').replace('_','-'),
            'title':title,'category':kind,'short':None,'topic':'','city':'','profile':'','local':'','localLabel':'',
            'description':'','urdu':'','headline':'','keywords':'','videos':[{'id':vid,'seconds':None,'date':published.date().isoformat()}]}})
    return results

if __name__=='__main__':
    dest=Path(sys.argv[1]).resolve()
    if dest.is_relative_to(HERE.parents[1]): raise ValueError('Keep draft reviews outside the public site')
    for attempt in range(3):
        try:
            with urlopen(Request(FEED,headers={'User-Agent':'SlashPromo video review/1.0'}),timeout=25) as res:
                raw=res.read(2_000_001)
            break
        except (URLError,TimeoutError):
            if attempt==2: raise
            time.sleep(10*(attempt+1))
    records=queue(raw,json.loads((HERE/'catalog.json').read_text()),json.loads((HERE.parents[1]/'assets/directory.json').read_text()))
    dest.write_text(json.dumps(records,ensure_ascii=False,indent=2))
    print(len(records),'new public uploads for review')
