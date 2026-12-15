"""Run with python3 -B scripts/videos/test_gallery.py from the integrated checkout."""
from build import ROOT, pages, path, cover, embed, check, ET, BASE, json, re, gallery, detail, video_map
from discover import queue, CHANNEL
from questions import guide
from build import STYLE, SCRIPT
from html import unescape
from html.parser import HTMLParser
from urllib.parse import unquote
from pathlib import Path
class Scan(HTMLParser):
    def __init__(self,text):
        super().__init__()
        self.tags=[]
        self.feed(text)
    def handle_starttag(self,t,a):
        self.tags.append((t,dict(a)))
    def at(self,t,k):
        return [a[k] for tag,a in self.tags if tag==t and k in a]
check()
sm=ET.parse(ROOT/'sitemap.xml')
urls=[n.text for n in sm.iterfind('.//{*}loc')]
assert (ROOT/'videos/index.html').read_text()==gallery()
assert all(url in gallery() and '?v=' in url for url in (STYLE,SCRIPT))
ai=json.loads((ROOT/'ai-map.json').read_text())
assert ai['total_urls']==len(urls)==len(set(urls))
assert {item['url']:item['lastmod'] for item in ai['pages']}=={n.find('{*}loc').text:n.find('{*}lastmod').text for n in sm.getroot()}
assert set(urls).issubset(set((ROOT/'llms-full.txt').read_text().split()))
assert '/assets/health-guide-referral-analytics.js' in gallery()
assert (ROOT/'video-sitemap.xml').read_text()==video_map()
assert (ROOT/'robots.txt').read_text().count('Sitemap: '+BASE+'/video-sitemap.xml')==1
assert (ROOT/'index.html').read_text().count('href="/videos/">Videos')==1
assert (ROOT/'assets/site.js').read_text().count('/* SlashPromo video navigation */')==1
vmap={n.find('{*}loc').text:n.find('{*}video') for n in ET.parse(ROOT/'video-sitemap.xml').getroot()}
assert len(vmap)==len(pages)
gallery_links=Scan(gallery()).at('a','href')
questions_seen=set()
titles=set()
for p in pages:
    main=p['videos'][0]
    url=BASE+path(p)
    assert urls.count(url)==1 and gallery_links.count(path(p))==1
    text=(ROOT/path(p)[1:]/'index.html').read_text()
    assert text==detail(p)
    assert STYLE in text and SCRIPT in text
    doc=Scan(text)
    data=json.loads(re.search('<script type="application/ld\\+json">(.*?)</script>',text).group(1))
    assert data['@type']=='VideoObject' and data['url']==url
    assert doc.at('iframe','src')==[data['embedUrl']]==[embed(main)]
    assert vmap[url].find('{*}player_loc').text==embed(main)
    assert vmap[url].find('{*}thumbnail_loc').text==data['thumbnailUrl'][0]==BASE+cover(main)
    assert data['uploadDate']==main['date']
    if main.get('seconds'):
        assert vmap[url].find('{*}duration').text==str(main['seconds'])
    else:
        assert vmap[url].find('{*}duration') is None and 'duration' not in data
    if p['profile']: assert p['profile'] in doc.at('a','href')
    assert all(BASE+h in urls for h in doc.at('a','href') if h.startswith('/')),p['slug']
    page=next(o for o in (json.loads(raw) for raw in re.findall(r'<script type="application/ld\+json">(.*?)</script>',text)) if o['@type']=='WebPage')
    assert page['mainEntity']['@id']==data['@id']==url+'#video'
    assert page['name']==data['name'] and page['name'] not in titles
    titles.add(page['name'])
    items=guide(p)['items']
    assert len(items)>=2 and len(page['hasPart'])==2*len(items)
    assert len(doc.at('details','id'))==len(items)
    for i,(q,a,uq,ua) in enumerate(items,1):
        key='faq-'+str(i)
        assert doc.at('details','id').count(key)==1
        assert gallery_links.count(path(p)+'#'+key)==1
        assert q.endswith('?') and uq.endswith('؟') and a and ua
        for lang,question,answer in [('en',q,a),('ur',uq,ua)]:
            assert question in unescape(text) and answer in unescape(text)
            assert (url,question) not in questions_seen
            questions_seen.add((url,question))
            obj=next(o for o in page['hasPart'] if o['name']==question)
            assert obj['url']==url+'#'+key and obj['inLanguage']==lang and obj['acceptedAnswer']['text']==answer
    assert any(url in unquote(h) for h in doc.at('a','href') if h.startswith('https://wa.me/'))
    for v in p['videos']: assert any(v['id'] in h for h in doc.at('a','href'))
directory=json.loads((ROOT/'assets/directory.json').read_text())
def example(ids,channel=CHANNEL):
    raw=f'<feed xmlns="http://www.w3.org/2005/Atom" xmlns:yt="http://www.youtube.com/xml/schemas/2015"><yt:channelId>{channel}</yt:channelId>'
    for vid in ids:
        raw+=f'<entry><yt:channelId>{channel}</yt:channelId><yt:videoId>{vid}</yt:videoId><title>Dr. Murk Channa in Sukkur</title><published>2026-12-15T02:00:00Z</published></entry>'
    return (raw+'</feed>').encode()
known=[v['id'] for p in pages for v in p['videos']]
assert queue(example(known),pages,directory)==[]
draft=queue(example(known+['sample12345']*2),pages,directory)
assert len(draft)==1 and draft[0]['status']=='pending review' and not draft[0]['draft']['profile']
assert len(draft[0]['profileSuggestions'])==1 and 'dr-murk-channa' in draft[0]['profileSuggestions'][0]
for bad in [example(known,'different'),example(['invalid']),example([])]:
    try: queue(bad,pages,directory)
    except ValueError: pass
    else: raise AssertionError('invalid feed accepted')
print('PASS: gallery,',len(vmap),'watch pages,',len(known),'video IDs,',len(questions_seen)//2,'bilingual FAQs, profiles, sharing, structured data, sitemaps, feed fixtures and duplicates.')
