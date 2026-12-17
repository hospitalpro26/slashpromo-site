"""Rebuild the reviewed static gallery from the repository root. Python 3.10+."""
import hashlib, html, json, re, sys
import questions
from pathlib import Path
from datetime import date
from urllib.parse import quote
from xml.etree import ElementTree as ET

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
BASE='https://slashpromo.com'
SITEMAP_URLS={n.text for n in ET.parse(ROOT/'sitemap.xml').iterfind('.//{*}loc')}
CHANNEL='https://www.youtube.com/@Slashcure'
ASSETS=ROOT/'assets/videos'
def versioned(name):
    revision=hashlib.sha256((ASSETS/name).read_bytes()).hexdigest()[:12]
    return '/assets/videos/'+name+'?v='+revision
STYLE=versioned('gallery.css')
SCRIPT=versioned('gallery.js')
pages=json.loads((HERE/'catalog.json').read_text())
e=html.escape
def path(p): return '/videos/'+p['slug']+'/'
def cover(v): return '/assets/videos/'+v['id']+('.jpg' if v.get('jpeg') else '.avif')
def embed(v): return 'https://www.youtube-nocookie.com/embed/'+v['id']
def youtube(p,v): return 'https://www.youtube.com/'+('shorts/' if p['short'] else 'watch?v=')+v['id']
def duration(v):
    return '%d:%02d'%divmod(v['seconds'],60) if v.get('seconds') else ''
def time_badge(v):
    return '<span class="time">'+duration(v)+'</span>' if duration(v) else ''
def time_text(v):
    return ' &nbsp; · &nbsp; '+duration(v) if duration(v) else ''
def heading(p): return questions.guide(p)['title']
def ld(data): return '<script type="application/ld+json">'+json.dumps(data,ensure_ascii=False).replace('<',r'\u003c')+'</script>'
def write(rel,content):
    out=ROOT/rel
    out.parent.mkdir(exist_ok=True,parents=True)
    out.write_text(content)
def check():
    seen=set()
    slugs=set()
    urls={n.text for n in ET.parse(ROOT/'sitemap.xml').iterfind('.//{*}loc')}
    for p in pages:
        slug=p['slug']
        if not re.fullmatch('[a-z0-9]+(-[a-z0-9]+)*',slug) or slug in slugs: raise ValueError(slug)
        slugs.add(slug)
        if p['local'] and BASE+p['local'] not in urls: raise ValueError(p['local'])
        if p['profile'] and not re.fullmatch(r'https://slashcure\.com/[a-z0-9-]+/[a-z0-9-]+/[a-z0-9-]+',p['profile']): raise ValueError(p['profile'])
        if p['category'] not in CATEGORIES or not p['urdu'] or not p['description'] or not p['videos']: raise ValueError(slug)
        for v in p['videos']:
            vid=v['id']
            if not re.fullmatch('[a-zA-Z0-9_-]{11}',vid) or vid in seen: raise ValueError(vid)
            if v.get('seconds') is not None and not 1<=v['seconds']<=28800: raise ValueError('duration')
            date.fromisoformat(v['date'])
            data=(ROOT/cover(v)[1:]).read_bytes()
            if v.get('jpeg'):
                if not data.startswith(b'\xff\xd8\xff') or not data.endswith(b'\xff\xd9'): raise ValueError('invalid JPEG')
            elif b'ftypavif' not in data[:40]: raise ValueError('missing AVIF thumbnail')
            seen.add(vid)

CATEGORIES=['Doctors','Hospitals','Health awareness','Procedures','Tutorials']
PLAY='<svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20"><path fill="currentColor" d="M6 3v18l15-9z"/></svg>'
YT='<svg aria-hidden="true" viewBox="0 0 28 20" width="24" height="18"><rect width="28" height="20" rx="6" fill="#df1429"/><path fill="white" d="M11 5v10l8-5z"/></svg>'
SEARCH='<svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2"><circle cx="10" cy="10" r="7"/><path d="M15 15l6 6"/></svg>'
HEADER=f'''<a href="#main" class="skip">Skip to content</a>
<header><div class="wrap bar"><a class="brand" href="/">Slash<b>Promo</b><small>.com</small></a>
<nav aria-label="Main"><a href="/doctors/">Find doctors</a><a href="/cities/">Cities</a><a href="/hospitals/">Hospitals</a><a href="/health-news/">Health news</a><a href="/videos/" aria-current="page">Videos</a></nav>
<a class="channel" href="{CHANNEL}" target="_blank" rel="noopener">{YT} @Slashcure ↗</a>
</div></header>'''
FOOTER='''<footer><div class="wrap"><b>SlashPromo</b> · Videos by <a href="https://www.youtube.com/@Slashcure">Slashcure</a>
<p>These videos provide general information. For personal advice, speak with a qualified clinician. Confirm current OPD hours on Slashcure before visiting.</p>
<a href="/privacy/">Privacy</a> &nbsp; <a href="/editorial-policy/">Editorial policy</a> &nbsp; <a href="/contact/">Contact</a></div></footer>'''
SINDH_EMERGENCY_STYLE = '''<style>
.sindh-emergency{padding:12px 16px;margin:0 0 16px;background:#fff4f2;border:1px solid #a22120;border-radius:12px;color:#571513}
.sindh-emergency a{display:inline-flex;align-items:center;min-height:44px;margin:4px 0;padding:6px 14px;border-radius:8px;background:#9f201e;color:#fff;font-weight:700;text-decoration:underline}
.sindh-emergency p+p{margin-top:4px}
</style>
'''
SINDH_EMERGENCY_INTROS = {
    'heart-attack-signs-in-urdu': '''<p><strong>Suspect a heart attack? Don’t wait to watch the video.</strong></p>
<p lang="ur" dir="rtl"><strong>دل کے دورے کا شک ہے؟ ویڈیو دیکھنے کا انتظار نہ کریں۔</strong></p>
''',
    'heartburn-acid-reflux-in-urdu': '''<p><strong>New chest pressure or suspected heart attack? Call an ambulance immediately.</strong></p>
<p lang="ur" dir="rtl"><strong>سینے میں نیا دباؤ ہو یا دل کے دورے کا شک ہو؟ فوراً ایمبولینس بلائیں۔</strong></p>
''',
}
def sindh_emergency_notice(slug):
    intro = SINDH_EMERGENCY_INTROS.get(slug)
    if not intro:
        return ''
    return '''<aside class="sindh-emergency" aria-label="Emergency ambulance guidance">
''' + intro + '''<a href="tel:1122">In Sindh, call 1122 <span lang="ur" dir="rtl">&nbsp;|&nbsp; سندھ میں 1122 پر کال کریں</span></a>
<p>Outside Sindh, call your local emergency service.</p>
<p lang="ur" dir="rtl">سندھ سے باہر اپنے مقامی ایمرجنسی نمبر پر کال کریں۔</p>
</aside>
'''

def document(title,desc,url,hero,body,schema,webpage=None):
    emergency_style = SINDH_EMERGENCY_STYLE if url.removeprefix('/videos/').rstrip('/') in SINDH_EMERGENCY_INTROS else ''
    title=e(title+' | SlashPromo')
    trail=[('Home','/'),('Video gallery','/videos/')]
    if url!='/videos/': trail.append((schema['name'],url))
    breadcrumbs={'@context':'https://schema.org','@type':'BreadcrumbList','itemListElement':[
        {'@type':'ListItem','position':i,'name':label,'item':BASE+u} for i,(label,u) in enumerate(trail,1)]}
    return f'''<!doctype html>
<html lang="en-PK"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>{title}</title><meta name="description" content="{e(desc)}"><link rel="canonical" href="{BASE+url}">
<meta name="robots" content="index,follow,max-image-preview:large,max-video-preview:-1"><meta name="theme-color" content="#102e46">
<meta property="og:title" content="{title}"><meta property="og:description" content="{e(desc)}"><meta property="og:url" content="{BASE+url}">
<meta property="og:type" content="{'website' if url=='/videos/' else 'video.other'}"><meta property="og:image" content="{BASE+cover(hero)}">
<meta name="twitter:card" content="summary_large_image"><link rel="stylesheet" href="{STYLE}">
{ld(schema)}{ld(breadcrumbs)}{ld(webpage) if webpage else ''}
{emergency_style}</head><body>{HEADER}<main class="wrap" id="main">{body}</main>{FOOTER}<script defer src="{SCRIPT}"></script><script defer src="/assets/health-guide-referral-analytics.js"></script></body></html>'''

def card(p,related=False):
    v=p['videos'][0]
    subtitle=' · '.join(filter(None,[p['topic'],p['city']]))
    tokens=' '.join([p['title'],p['category'],subtitle,p['urdu'],p['keywords'],p['description'],p['headline']])
    badge='<span class="count">2 clips</span>' if len(p['videos'])>1 else ''
    ur=f'<span lang="ur" dir="rtl">{e(p["headline"])}</span>' if p['headline'] and not related else ''
    if not related:
        tokens+=' '+' '.join(' '.join(item) for item in questions.guide(p)['items'])
    return f'''<a class="card {'portrait' if p['short'] else 'wide'}" href="{path(p)}" data-key="{e(tokens)}" data-category="{p['category']}" data-city="{e(p['city'])}" data-total="{len(p['videos'])}">
<span class="cover"><img src="{cover(v)}" alt="" {'loading="lazy"' if p['short'] else ''}>{badge}<span class="play">{PLAY}</span>{time_badge(v)}</span>
<span class="meta">{e(subtitle)}</span><strong>{e(p['title'])}</strong>{ur}</a>'''

def gallery():
    options=''.join(f'<option>{e(c)}</option>' for c in sorted({p['city'] for p in pages if p['city']}))
    buttons=''.join(f'<button type="button" data-tab="{s}" aria-pressed="{str(s=="All videos").lower()}">{s}</button>' for s in ['All videos',*CATEGORIES,'Shorts'])
    top=f'''<section class="tools"><div><h1>Video gallery</h1><p lang="ur" dir="rtl">ڈاکٹروں سے ملیے اور صحت کے بارے میں جانیے</p></div>
<div class="search" hidden><label>{SEARCH}<input type="search" placeholder="Search videos and questions…" aria-label="Search videos and questions" dir="auto"></label>
<select aria-label="Filter by city"><option value="">All cities</option>{options}</select></div></section>
<div class="filters" role="group" aria-label="Video categories" hidden>{buttons}</div>
<div class="results" hidden><span role="status" aria-live="polite"></span><button type="button">Clear filters</button></div>'''
    index=[]
    for p in pages:
        items=questions.guide(p)['items']
        rows=''.join(f'<a href="{path(p)}#faq-{i}"><span>{e(q)}</span><span lang="ur" dir="rtl">{e(uq)}</span></a>' for i,(q,a,uq,ua) in enumerate(items,1))
        index.append(f'<div data-guide="{path(p)}"><h3>{e(p["title"])}</h3>{rows}</div>')
    count=sum(len(questions.guide(p)['items']) for p in pages)
    top+=f'''<details class="question-index" id="browse"><summary>Browse questions <span class="q-count">{count}</span><span lang="ur" dir="rtl">سوالات دیکھیں</span></summary><div class="topics">{''.join(index)}</div></details>'''
    wide_label='Videos' if any(p.get('auto') and not p['short'] for p in pages) else 'Health guides in Urdu'
    for short,name in [(False,wide_label),(True,'YouTube Shorts')]:
        items=[p for p in pages if p['short']==short]
        count=sum(len(p['videos']) for p in items)
        top+=f'''<section class="shelf"><h2>{name}<span>{count}</span></h2><div class="{'shorts' if short else 'guides'}">{''.join(card(p) for p in items)}</div></section>'''
    schema={'@context':'https://schema.org','@type':'CollectionPage','url':BASE+'/videos/','name':'SlashPromo video gallery','mainEntity':{'@type':'ItemList','itemListElement':[{'@type':'ListItem','position':i+1,'url':BASE+path(p),'name':p['title']} for i,p in enumerate(pages)]}}
    return document('Health videos and FAQs in Pakistan | Doctors and hospitals','Find videos by doctor, hospital and city in Pakistan. Read answers in English and Urdu about clinics, OPD schedules, endoscopy and skin health.','/videos/',pages[0]['videos'][0],top,schema)

def detail(p):
    url=BASE+path(p)
    v=p['videos'][0]
    published=date.fromisoformat(v['date']).strftime('%d %b %Y')
    media=f'''<div class="player"><iframe src="{embed(v)}" title="{e(p['title'])}" allow="autoplay; encrypted-media; picture-in-picture; fullscreen" referrerpolicy="strict-origin-when-cross-origin" allowfullscreen></iframe></div>'''
    links=''
    if p['profile']:
        action='Appointments on Slashcure' if '/dr-' in p['profile'] else 'Check OPD on Slashcure'
        links+=f'<a class="btn" href="{p["profile"]}">{action} ↗</a>'
    if p.get('tutorial') in ('search','appointment','video','hospital','opd','use','share'):
        links+='<a class="btn" href="https://slashcure.com/">Open Slashcure ↗</a>'
    elif p['category']=='Tutorials': links+='<a class="btn" href="https://slashcure.com/register/doctor">Doctor registration ↗</a>'
    if p['local']: links+=f'<a class="secondary" href="{p["local"]}">{e(p["localLabel"])} →</a>'
    city_path='/'+p['city'].lower().replace(' ','-')+'/'
    if p['city'] and BASE+city_path in SITEMAP_URLS:
        links+=f'<a class="secondary" href="/{p["city"].lower().replace(" ","-")}/">Explore {e(p["city"])}</a>'
    if p['category']=='Doctors': links+='<a class="secondary" href="/specialties/">Browse specialties</a>'
    alt=''
    if len(p['videos'])>1:
        other=p['videos'][1]
        alt=f'<div class="alternate"><button hidden data-alt="{embed(other)}" data-main="{embed(v)}" data-date="{other["date"]}">Show earlier clip</button><a href="{youtube(p,other)}" target="_blank" rel="noopener">Earlier clip on YouTube · {duration(other)} ↗</a></div>'
    def rank(q):
        return (10*int(bool(p['profile']) and p['profile']==q['profile'])+6*int('endoscopy' in p['slug'] and 'endoscopy' in q['slug'])+3*int(p['topic']==q['topic'])+2*int(p['category']==q['category'])+int(p['city']==q['city']))
    more=sorted((q for q in pages if q!=p),key=rank,reverse=True)[:4]
    guide=questions.guide(p)
    body=f'''<div class="watch-nav"><a href="/videos/" class="back">← All videos</a><a href="#questions">Questions and answers ↓</a></div>
{sindh_emergency_notice(p['slug'])}<article class="watch {'vertical' if p['short'] else ''}">{media}
<div class="info"><div class="meta">{e(p['category'])} &nbsp; / &nbsp; {e(' · '.join(filter(None,[p['topic'],p['city']])))}</div>
<h1>{e(p["title"])}</h1><small>Slashcure &nbsp; · &nbsp; <time datetime="{v['date']}">{published}</time>{time_text(v)}</small>
<p>{e(p['description'])}</p><p lang="ur" dir="rtl">{e(p['urdu'])}</p>
<div class="actions">{links}</div>
<div class="share"><a href="{youtube(p,v)}" target="_blank" rel="noopener">{YT} Watch on YouTube ↗</a><a href="https://wa.me/?text={quote(p["title"]+" "+url,safe='')}" target="_blank" rel="noopener noreferrer">Share on WhatsApp ↗</a></div>{alt}</div></article>
{questions.section(p)}
<section class="shelf"><h2>More to watch</h2><div class="related">{''.join(card(q,True) for q in more)}</div></section>'''
    schema={'@context':'https://schema.org','@type':'VideoObject','name':heading(p),'description':p['description'],'thumbnailUrl':[BASE+cover(v)],'uploadDate':v['date'],'duration':f"PT{v['seconds']}S",'embedUrl':embed(v),'url':url,'publisher':{'@type':'Organization','name':'Slashcure','url':'https://slashcure.com/'},'sameAs':youtube(p,v)}
    if not v.get('seconds'): del schema['duration']
    schema.update({'@id':url+'#video','mainEntityOfPage':{'@id':url},'keywords':guide['topic']})
    return document(heading(p),p['description'],path(p),v,body,schema,questions.page_schema(p,url))

def video_map():
    sm=ET.Element('urlset',{'xmlns':'http://www.sitemaps.org/schemas/sitemap/0.9','xmlns:video':'http://www.google.com/schemas/sitemap-video/1.1'})
    for p in pages:
        v=p['videos'][0]
        entry=ET.SubElement(sm,'url')
        ET.SubElement(entry,'loc').text=BASE+path(p)
        node=ET.SubElement(entry,'video:video')
        for key,value in [('thumbnail_loc',BASE+cover(v)),('title',heading(p)),('description',p['description']),('player_loc',embed(v)),('duration',str(v['seconds'])),('publication_date',v['date'])]:
            if key=='duration' and not v.get('seconds'): continue
            ET.SubElement(node,'video:'+key).text=value
    ET.indent(sm)
    return ET.tostring(sm,encoding='unicode',xml_declaration=True)+'\n'

def integrate(stamp,changed):
    # Merge into the latest site. Refuse an unexpected structure instead of replacing page content.
    date.fromisoformat(stamp)
    home=(ROOT/'index.html').read_text()
    anchor='<a href="/health-news/">Health news</a>'
    if 'href="/videos/"' not in home:
        if home.count(anchor)!=1: raise ValueError('Review homepage nav')
        home=home.replace(anchor,anchor+'\n   <a href="/videos/">Videos</a>')
        home=home.replace('<a href="/health-news/">Health news &amp; updates</a>','<a href="/videos/">Video gallery</a><a href="/health-news/">Health news &amp; updates</a>')
        home=home.replace('</head>','<style>@media(min-width:761px) and (max-width:1150px){.home-20261118 .nav{gap:10px;font-size:12px;flex-wrap:wrap;justify-content:flex-end;padding-block:8px}}</style>\n</head>')
    js=(ROOT/'assets/site.js').read_text()
    start='/* SlashPromo video navigation */'
    end='/* End video navigation */'
    links={p['local']:path(p) for p in reversed(pages) if p['local'] and p['local'].startswith(('/doctors/','/hospitals/'))}
    block=start+'\n'+(HERE/'navigation.js').read_text().replace('/*PROFILE_MAP*/{}',json.dumps(links,indent=2))+'\n'+end
    if start in js:
        if end not in js: raise ValueError('Incomplete navigation')
        js=js[:js.index(start)]+block+js[js.index(end)+len(end):]
    else: js=js.rstrip()+'\n\n'+block+'\n'
    sm=(ROOT/'sitemap.xml').read_text()
    if sm.count('</urlset>')!=1: raise ValueError('Review main sitemap')
    old_dates={n.find('{*}loc').text:n.find('{*}lastmod').text for n in ET.fromstring(sm)}
    sm=re.sub(r'(?m)^  <url><loc>https://slashpromo\.com/videos/[^<]*</loc><lastmod>[^<]+</lastmod></url>\n','',sm)
    if home!=(ROOT/'index.html').read_text():
        sm=re.sub(r'(<loc>https://slashpromo\.com/</loc><lastmod>)[^<]+',r'\g<1>'+stamp,sm)
    entries=''
    for route in ['/videos/']+[path(p) for p in pages]:
        modified=stamp if route in changed else old_dates.get(BASE+route,stamp)
        entries+=f'  <url><loc>{BASE}{route}</loc><lastmod>{modified}</lastmod></url>\n'
    sm=sm.replace('</urlset>',entries+'</urlset>')
    doc=ET.fromstring(sm)
    # Preserve the existing order and metadata of non-video records.
    index=json.loads((ROOT/'ai-map.json').read_text())
    inventory=(ROOT/'llms-full.txt').read_text()
    intro=(ROOT/'llms.txt').read_text()
    records={x['url']:x for x in index['pages']}
    canonical={n.find('{*}loc').text:n.find('{*}lastmod').text for n in doc}
    if set(records).difference(canonical): raise ValueError('Unexpected inventory change')
    for link,modified in canonical.items():
        if link.startswith(BASE+'/videos/'):
            records[link]={'url':link,'lastmod':modified,'type':'video-gallery' if link==BASE+'/videos/' else 'video'}
            if link not in inventory.split(): inventory=inventory.rstrip()+'\n- '+link+'\n'
        elif link==BASE+'/': records[link]['lastmod']=modified
        elif records[link]['lastmod']!=modified: raise ValueError('Unrelated metadata mismatch: '+link)
    index.update(generated_on=stamp,total_urls=len(records),pages=list(records.values()))
    index['related']['video_sitemap']=BASE+'/video-sitemap.xml'
    if BASE+'/videos/' not in intro:
        intro=intro.rstrip()+'\n\n## Slashcure video gallery\n- Health guides in Urdu and doctor and hospital introductions · '+BASE+'/videos/\n'
    write('ai-map.json',json.dumps(index,ensure_ascii=False,indent=2)+'\n')
    write('llms-full.txt',inventory)
    write('llms.txt',intro)
    robots=(ROOT/'robots.txt').read_text()
    if BASE+'/video-sitemap.xml' not in robots: robots=robots.rstrip()+'\nSitemap: '+BASE+'/video-sitemap.xml\n'
    for name,data in [('index.html',home),('assets/site.js',js),('sitemap.xml',sm),('robots.txt',robots)]: write(name,data)

def rebuild(stamp=None):
    check()
    changed=set()
    def render(route,html):
        file=route[1:]+'index.html'
        if not (ROOT/file).exists() or (ROOT/file).read_text()!=html:
            changed.add(route)
            write(file,html)
    render('/videos/',gallery())
    for p in pages: render(path(p),detail(p))
    write('video-sitemap.xml',video_map())
    if stamp: integrate(stamp,changed)
    print(len(pages),'watch pages,',sum(len(p['videos']) for p in pages),'videos')
    return changed

if __name__=='__main__':
    rebuild(sys.argv[1] if len(sys.argv)>1 else None)
