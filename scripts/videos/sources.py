"""Read public metadata only. Never use a URL from feed text as a request target."""
import json
import re
import time
import unicodedata
from html.parser import HTMLParser
from urllib.error import URLError
from urllib.parse import urlencode, urlsplit
from urllib.request import build_opener, HTTPRedirectHandler, Request
from xml.etree import ElementTree as ET
from discover import NS, CHANNEL, FEED

class Hold(ValueError):
    """Public upload needs review or a later retry."""

def norm(text):
    text=unicodedata.normalize('NFKC',text).casefold()
    text=re.sub(r'\bpanoaqil\b','pano aqil',text)
    text=re.sub(r'\b(?:centre|center)\b','center',text)
    text=text.replace('paediatric','pediatric').replace('orthopaedic','orthopedic')
    text=text.replace('gynaecolog','gynecolog').replace('laproscopic','laparoscopic')
    return ' '.join(re.findall(r'[^\W_]+',text))

class SameHost(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        before,after=urlsplit(req.full_url),urlsplit(newurl)
        if after.scheme!='https' or before.netloc!=after.netloc:
            raise Hold('Unexpected redirect')
        return super().redirect_request(req,fp,code,msg,headers,newurl)

def request(url,limit=2_000_000):
    if urlsplit(url).netloc not in {'www.youtube.com','i.ytimg.com','slashcure.com'}:
        raise Hold('Unapproved metadata source')
    req=Request(url,headers={'User-Agent':'SlashPromoPublicDirectoryChecker/1.0 (https://slashpromo.com)'})
    for attempt in range(3):
        try:
            with build_opener(SameHost()).open(req,timeout=12) as response:
                body=response.read(limit+1)
                if response.status!=200 or len(body)>limit:
                    raise Hold('Invalid metadata response')
                return response.geturl(),body
        except (URLError,OSError) as exc:
            status=getattr(exc,'code',0)
            if attempt==2 or status in (400,401,403,404):
                raise Hold('Public source unavailable: '+urlsplit(url).hostname+' '+str(status)) from exc
            time.sleep(2**attempt)

def feed_details(raw):
    if len(raw)>2_000_000 or b'<!DOCTYPE' in raw.upper():
        raise Hold('Invalid channel feed')
    root=ET.fromstring(raw)
    if root.findtext('yt:channelId','',NS) not in (CHANNEL,CHANNEL[2:]):
        raise Hold('Wrong channel')
    info={}
    for entry in root.findall('a:entry',NS):
        vid=entry.findtext('yt:videoId','',NS)
        if not re.fullmatch('[A-Za-z0-9_-]{11}',vid) or entry.findtext('yt:channelId','',NS)!=CHANNEL:
            raise Hold('Bad upload identity')
        link=entry.find('a:link',NS)
        href=link.get('href','') if link is not None else ''
        desc=entry.findtext('{http://search.yahoo.com/mrss/}group/{http://search.yahoo.com/mrss/}description','')
        data={'title':entry.findtext('a:title','',NS).strip(),'body':desc,
              'short':urlsplit(href).path=='/shorts/'+vid}
        if vid in info and info[vid]!=data:
            raise Hold('Conflicting feed entries')
        info[vid]=data
    if not info:
        raise Hold('No feed entries')
    return info

def player(vid,title):
    if not re.fullmatch('[A-Za-z0-9_-]{11}',vid):
        raise Hold('Invalid video ID')
    target='https://www.youtube.com/watch?v='+vid
    _,data=request('https://www.youtube.com/oembed?'+urlencode({'url':target,'format':'json'}),100_000)
    meta=json.loads(data)
    channel=meta.get('author_url','').rstrip('/').casefold()
    expected={'https://www.youtube.com/@slashcure','https://www.youtube.com/channel/'+CHANNEL.lower()}
    if (meta.get('type')!='video' or channel not in expected or
            norm(meta.get('title',''))!=norm(title) or
            '/embed/'+vid not in meta.get('html','')):
        raise Hold('Check YouTube owner, video or title')

def thumbnail(vid,short):
    if not re.fullmatch('[A-Za-z0-9_-]{11}',vid):
        raise Hold('Invalid cover ID')
    for name in (['oar2.jpg','hqdefault.jpg'] if short else ['hqdefault.jpg']):
        try:
            _,data=request(f'https://i.ytimg.com/vi/{vid}/{name}',1_500_000)
            if len(data)>1800 and data[:3]==b'\xff\xd8\xff' and data[-2:]==b'\xff\xd9':
                return data
        except Hold:
            continue
    raise Hold('No valid thumbnail')

PROFILE=re.compile(r'https://slashcure\.com/([a-z0-9-]+)/([a-z0-9-]+)/([a-z0-9-]+)')
def profile_kind(url):
    matched=PROFILE.fullmatch(url)
    if not matched: return ''
    if matched[1]=='hospitals': return 'Hospitals'
    return 'Doctors' if matched[3].startswith('dr-') else ''

class Profile(HTMLParser):
    def __init__(self):
        super().__init__()
        self.tag=''
        self.text={'h1':[],'h2':[],'title':[]}
        self.canonical=''
    def handle_starttag(self,tag,attrs):
        if tag in self.text:
            self.tag=tag
            self.text[tag].append('')
        if tag=='link' and dict(attrs).get('rel')=='canonical':
            self.canonical=dict(attrs).get('href') or ''
    def handle_endtag(self,tag):
        if tag==self.tag: self.tag=''
    def handle_data(self,s):
        if self.tag: self.text[self.tag][-1]+=s

def verify_profile(provider):
    url=provider['profile']
    if profile_kind(url)!=provider['category']: raise Hold('No direct profile')
    final,data=request(url,4_000_000)
    doc=Profile()
    doc.feed(data.decode('utf-8','replace'))
    if final.rstrip('/')!=url or (doc.canonical and doc.canonical.rstrip('/')!=url):
        raise Hold('Profile address changed')
    name=norm(provider['name'])
    actual=doc.text['h1']+doc.text['title']
    if not any(' '+name+' ' in ' '+norm(s)+' ' for s in actual):
        raise Hold('Profile name not confirmed')
    city=norm(provider['city'])
    if not any(' '+city+' ' in ' '+norm(s)+' ' for s in actual):
        raise Hold('Profile city not confirmed')
    if provider['category']=='Doctors' and not any(
            norm(s) in (name+' verified',name.replace('prof dr ','dr ')+' verified')
            for s in doc.text['h2']):
        raise Hold('Verified doctor heading not found')
    return norm(' '.join(actual))

def probe():
    # Read-only integration check, also useful when the feed has no new entries.
    raw=request(FEED)[1]
    entries=feed_details(raw)
    print('Official channel feed:',len(entries),'uploads;',sum(v['short'] for v in entries.values()),'Shorts')
    vid,item=next(iter(entries.items()))
    for label,call in [
        ('player',lambda: player(vid,item['title'])),
        ('cover',lambda: thumbnail(vid,item['short'])),
        ('doctor',lambda: verify_profile(dict(category='Doctors',name='Dr. Murk Channa',city='Sukkur',
            profile='https://slashcure.com/gastroenterologists/sukkur/dr-murk-channa'))),
        ('hospital',lambda: verify_profile(dict(category='Hospitals',name='Ali Medical Center Khairpur Mir\'s',city='Khairpur',
            profile='https://slashcure.com/hospitals/khairpur/ali-medical-center-khairpur')))]:
        try:
            result=call()
            print(label, 'OK', len(result) if isinstance(result,bytes) else (result or '')[:120])
        except (Hold,ValueError) as exc:
            print('::warning::'+label+' '+str(exc)[:130])

if __name__=='__main__': probe()
