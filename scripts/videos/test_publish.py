"""Exercise a full sync and a repeat in an isolated, offline copy of the site."""
import json
from pathlib import Path
from datetime import datetime,timezone
import shutil
import subprocess
import sys
import tempfile
from urllib.parse import urlsplit, parse_qs
from xml.sax.saxutils import escape
from unittest.mock import patch
import publish
import sources
import build
from discover import CHANNEL, FEED

ROOT=build.ROOT
DOCTOR='Dr. Murk Channa | Gastroenterologist in Sukkur | Slashcure'
PROFILE='https://slashcure.com/gastroenterologists/sukkur/dr-murk-channa'
HOSPITAL='https://slashcure.com/hospitals/khairpur/ali-medical-center-khairpur'
GUIDE='How to book an appointment on Slashcure'

def sandbox():
    with tempfile.TemporaryDirectory() as temp:
        dest=Path(temp)/'site'
        if '--audit' in sys.argv:
            shutil.copytree(ROOT,dest,ignore=shutil.ignore_patterns('.git','node_modules','android'))
        else:
            for name in ('scripts/videos','videos','assets/videos'):
                shutil.copytree(ROOT/name,dest/name)
            for name in ('index.html','robots.txt','sitemap.xml','video-sitemap.xml',
                         'assets/site.js','assets/directory.json','llms-full.txt','llms.txt','ai-map.json'):
                shutil.copy2(ROOT/name,dest/name)
            if (ROOT/'.gitignore').exists(): shutil.copy2(ROOT/'.gitignore',dest/'.gitignore')
        subprocess.run(['git','init','-q','-b','main'],cwd=dest,check=True)
        (dest/'.git'/'fixture').touch()
        subprocess.run([sys.executable,'-B','scripts/videos/test_publish.py','--fixture',*sys.argv[1:]],cwd=dest,check=True)

def fixture():
    git=publish.git
    def commit():
        git('-c','user.email=fixture@example.com','-c','user.name=Fixture','commit','-qm','Test only')
    git('add','.')
    commit()
    directory=json.loads((ROOT/'assets/directory.json').read_text())
    known=publish.providers(directory,build.pages,{u.removeprefix(build.BASE) for u in build.SITEMAP_URLS})
    chosen=publish.choose(DOCTOR,'',known)
    assert chosen['provider']['profile']==PROFILE
    assert publish.choose('Meet Dr Murk Channa',PROFILE+'/',known)['provider']['profile']==PROFILE
    assert publish.choose('How to join Slashcure as a doctor','',known)['tutorial']=='register'
    def reject(call):
        try: call()
        except sources.Hold: return
        raise AssertionError('Expected a hold')
    reject(lambda: publish.choose(DOCTOR,'',known+[chosen['provider']]))
    reject(lambda: publish.profile_page(chosen,'dr murk channa cardiology in sukkur'))
    for markup in ('<h2>Dr Murk Channa</h2>','<h2>Dr Murk Channa Verified</h2><link rel="canonical" href="'+HOSPITAL+'">'):
        with patch.object(sources,'request',return_value=(PROFILE,('<h1>'+DOCTOR+'</h1>'+markup).encode())):
            reject(lambda: sources.verify_profile(chosen['provider']))
    with patch.object(sources,'request',return_value=(PROFILE,b'{"type":"video","author_url":"https://www.youtube.com/@other"}')):
        reject(lambda: sources.player('autoDoc0001',DOCTOR))

    known_id=build.pages[-1]['videos'][0]['id']
    rows=[
        ('autoDoc0001',DOCTOR,'Full profile and OPD timings: '+PROFILE,True),
        ('autoHos0001','Ali Medical Center | Khairpur | Slashcure',HOSPITAL,True),
        ('autoTut0001',GUIDE,'Visit https://slashcure.com/',False),
        (known_id,'Already in catalog','',False),
        ('autoDoc0001',DOCTOR,'Full profile and OPD timings: '+PROFILE,True),
        ('unknown0001','Dr. New Person | Sukkur','',True),
        ('noProf00001','Dr. Ammara Gill in Lahore','https://slashcure.com/hospitals/lahore/example',True),
        ('medAdvice01','What is diabetes? '+DOCTOR,'',True),
        ('medAdvice02',DOCTOR,'Treatment and prevention of diabetes',True),
        ('medAdvice03',GUIDE,'بلڈ پریشر کی دوائیں',False),
        ('medAdvice04',DOCTOR,'Take 10 mg twice daily',True),
        ('different01',DOCTOR.replace('Sukkur','Lahore'),PROFILE,False),
        ('different02',DOCTOR.replace('Gastroenterologist','Urologist'),PROFILE,False),
        ('different03',DOCTOR,HOSPITAL,False),
        ('different04',DOCTOR,'https://slashcure.com.example.org/doctor',True),
        ('dangerous01','<script>alert()</script>'+DOCTOR,'',True),
        ('sameImage01','How to use Slashcure','',False),
        ('noCover0001','How to find a doctor on Slashcure','',False)]
    xml=f'<feed xmlns="http://www.w3.org/2005/Atom" xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/"><yt:channelId>{CHANNEL}</yt:channelId>'
    for vid,title,body,short in rows:
        assert len(vid)==11,vid
        href='https://www.youtube.com/'+('shorts/' if short else 'watch?v=')+vid
        xml+=f'<entry><yt:channelId>{CHANNEL}</yt:channelId><yt:videoId>{vid}</yt:videoId><link href="{href}"/><title>{escape(title)}</title><published>2026-12-15T01:00:00Z</published><media:group><media:description>{escape(body)}</media:description></media:group></entry>'
    raw=(xml+'</feed>').encode()
    reject(lambda: sources.feed_details(raw.replace(CHANNEL.encode(),b'other')))
    def fake(url,*args):
        if url==FEED: return url,raw
        if url==PROFILE:
            return url,f'<title>{DOCTOR}</title><h1>Dr. Murk Channa</h1><h2>Dr. Murk Channa Verified</h2>'.encode()
        if url==HOSPITAL:
            return url,b"<title>Ali Medical Center Khairpur Mir's</title><h1>Ali Medical Center</h1>"
        if url.startswith('https://www.youtube.com/oembed?'):
            vid=parse_qs(urlsplit(url).query)['url'][0].split('v=')[1]
            title=next(row[1] for row in rows if row[0]==vid)
            return url,json.dumps(dict(title=title,author_url='https://www.youtube.com/@Slashcure',
                          html=f'<iframe src="https://www.youtube.com/embed/{vid}"></iframe>',type='video')).encode()
        if url.startswith('https://i.ytimg.com/vi/'):
            vid=url.split('/')[-2]
            if vid=='noCover0001': return url,b'missing cover'
            if vid=='sameImage01': vid='autoTut0001'
            return url,b'\xff\xd8\xff'+vid.encode()*210+b'\xff\xd9'
        raise AssertionError('Unexpected request')
    stamp=datetime.now(timezone.utc).date().isoformat()
    initial=len(build.pages)
    with patch.object(sources,'request',side_effect=fake):
        waiting,new,skipped=publish.process(raw,stamp)
        assert len(new)==3 and len(waiting)==len(rows)-5 and skipped==1,([p['title'] for p in new],[(d['draft']['title'],d['reason']) for d in waiting])
        assert git('status','--porcelain')==''
        waiting,new,_=publish.process(raw,stamp,True)
        assert [p['category'] for p in new]==['Doctors','Hospitals','Tutorials']
        assert new[0]['profile']==PROFILE and new[1]['profile']==HOSPITAL
        assert new[0]['short'] and not new[2]['short']
        assert len(build.pages)==initial+3
        outside=ROOT/'unexpected.txt'
        outside.write_text('extra')
        try: publish.stage(new)
        except RuntimeError: pass
        else: raise AssertionError('Staged an unrelated file')
        outside.unlink()
        publish.stage(new)
        subprocess.run([sys.executable,'-B','scripts/videos/test_gallery.py'],check=True)
        if '--audit' in sys.argv:
            subprocess.run(['bash','scripts/videos/audit.sh'],check=True)
        assert 'medAdvice' not in (ROOT/'videos/index.html').read_text()
        commit()
        _,again,total=publish.process(raw,stamp,True)
        assert not again and total==4 and not git('status','--porcelain')
        print('PASS: three eligible uploads,',len(waiting),'held, duplicate IDs skipped, no changes on repeat.')

if __name__=='__main__':
    if '--fixture' in sys.argv:
        if not (ROOT/'.git/fixture').is_file() or subprocess.check_output(['git','remote'],cwd=ROOT):
            raise RuntimeError('Fixture requires an isolated temporary repository')
        fixture()
    else: sandbox()
