"""Reviewed bilingual questions and limited, fact-based templates for future uploads."""
from html import escape as e
from pathlib import Path
import json

REVIEWED=json.loads(Path(__file__).with_suffix('.json').read_text())
TIPS={
 'appointment':('How can I request a doctor appointment on Slashcure?', 'Find your doctor, check the clinic and request a time through the profile. Confirm the appointment before travelling.', 'سلیش کیور پر ڈاکٹر سے ملاقات کا وقت کیسے لوں؟','ڈاکٹر تلاش کریں، کلینک دیکھیں اور پروفائل سے ملاقات کی درخواست کریں۔ جانے سے پہلے وقت کی تصدیق کریں۔'),
 'register':REVIEWED['join-slashcure']['items'][0],
 'search':('How do I find a doctor by city?', 'Open the doctor directory, select your city and look for the name or specialty you need.', 'اپنے شہر میں ڈاکٹر کیسے تلاش کروں؟','ڈاکٹروں کی فہرست میں شہر منتخب کریں اور نام یا شعبے سے تلاش کریں۔'),
 'hospital':('How do I find the right hospital branch?', 'Search the hospital directory by name and check the city and address on the listing.', 'ہسپتال کی درست برانچ کیسے تلاش کروں؟','ہسپتال کا نام تلاش کریں اور اس کے صفحے پر شہر اور پتہ دیکھیں۔'),
 'opd':('How can I check today’s OPD on Slashcure?', 'Open the clinic listing and check today’s session for the doctor. Confirm any changes with the clinic.', 'آج کی او پی ڈی کیسے دیکھوں؟','کلینک کے صفحے پر ڈاکٹر کے آج کے اوقات دیکھیں اور کلینک سے تازہ وقت کی تصدیق کریں۔'),
 'video':('Where can I ask for a video consultation?', 'Look for an online consultation option on the doctor’s profile. Confirm availability before booking.', 'ویڈیو مشورے کی درخواست کہاں کروں؟','ڈاکٹر کے پروفائل پر آن لائن مشورے کی سہولت تلاش کریں اور پہلے دستیابی معلوم کریں۔'),
 'share':('How do I share a doctor’s public profile?', 'Open the public profile and share its address from your browser. Check the doctor’s name and city first.', 'ڈاکٹر کا پروفائل کیسے شیئر کروں؟','عوامی پروفائل پر ڈاکٹر کا نام اور شہر دیکھیں اور براؤزر سے اس صفحے کا لنک بھیجیں۔'),
 'use':('Where should I start on Slashcure?', 'Choose the doctors or hospitals directory and check the city before opening a listing.', 'سلیش کیور پر کہاں سے شروع کروں؟','ڈاکٹر یا ہسپتال کی فہرست منتخب کریں اور پروفائل کھولنے سے پہلے شہر دیکھیں۔')
}

def guide(p):
    if p['slug'] in REVIEWED: return REVIEWED[p['slug']]
    name=p['title'].split(' · ')[0]
    city,topic=p['city'],p['topic']
    if p['category']=='Tutorials':
        items=[TIPS[p['tutorial']],('Where can I follow the steps in this video?',p['description']+' Open Slashcure using the link on this page.', 'ویڈیو میں دکھائے گئے مراحل کہاں مکمل کروں؟',p['urdu']+' یہاں دیے گئے لنک سے سلیش کیور کھولیں۔')]
    elif p['category']=='Doctors' and p.get('auto'):
        items=[(f'Who is {name} in {city}?',f'{name} is a {topic.lower()} in {city}. The linked Slashcure profile has current consultation details.',f'{name} کا شعبہ اور شہر کیا ہے؟',f'{name} کا شعبہ {topic} ہے اور شہر {city} ہے۔ مشورے کی تفصیل پروفائل پر دیکھیں۔'),
               (f'How do I check appointments for {name}?',f'Open the profile, check the clinic in {city} and confirm the time with the clinic before your visit.',f'{name} سے ملاقات کا وقت کیسے معلوم کروں؟','پروفائل میں متعلقہ کلینک دیکھیں اور جانے سے پہلے ملاقات کے وقت کی تصدیق کریں۔')]
    elif p['category']=='Hospitals' and p.get('auto'):
        items=[(f'Where can I find directions to {name}?',f'Open the hospital’s Slashcure page for the location in {city}. Check the branch before travelling.',f'{name} کا پتہ کیسے دیکھوں؟',f'سلیش کیور پر ہسپتال کا صفحہ کھولیں اور {city} میں متعلقہ برانچ کا پتہ دیکھیں۔'),
               (f'How do I check the OPD at {name}?','Check the hospital listing for the doctor you want to see. Confirm the day and time for that doctor’s clinic.',f'{name} کی او پی ڈی کیسے دیکھوں؟','ہسپتال کی فہرست میں مطلوبہ ڈاکٹر تلاش کر کے ان کے کلینک کے دن اور وقت کی تصدیق کریں۔')]
    else:
        raise ValueError('Add reviewed questions before publishing '+p['slug'])
    return dict(title=p['title']+(f', {topic} in {city}' if city else ''),topic=topic,items=items)

def section(p):
    data=guide(p)
    rows=[]
    for i,(q,a,uq,ua) in enumerate(data['items'],1):
        mark='faq-'+str(i)
        expanded=' open' if i==1 else ''
        rows.append(f'''<details id="{mark}"{expanded}>
<summary><span>{e(q)}</span><span lang="ur" dir="rtl">{e(uq)}</span></summary>
<div class="reply"><p>{e(a)}</p><p lang="ur" dir="rtl">{e(ua)}</p>
<a class="answer-link" href="#{mark}">Link to answer</a><button type="button" hidden data-copy="{mark}">Copy link</button></div></details>''')
    refs=[]
    if p['profile']: refs.append((p['profile'],'Slashcure hospital listing' if p['category']=='Hospitals' else 'Slashcure doctor profile'))
    if data.get('link'): refs.append((data['link'],data['label']))
    if not refs: refs.append(('https://slashcure.com/','Slashcure'))
    links=''.join(f'<a href="{e(url)}">{e(label)} ↗</a>' for url,label in refs)
    note=''
    if data.get('link','').startswith(('https://www.cdc.gov/','https://www.nhs.uk/','https://www.niddk.nih.gov/')):
        note='<p class="health-note">For personal advice, speak with your clinician. <span lang="ur" dir="rtl">اپنی صحت کے بارے میں ڈاکٹر سے مشورہ کریں۔</span></p>'
    return f'''<section id="questions" class="qa" aria-labelledby="qa-title"><div>
<h2 id="qa-title">Common questions</h2><p lang="ur" dir="rtl">عام سوالات</p>
<div class="refs"><strong>Sources and links</strong>{links}</div></div>
<div class="answers">{''.join(rows)}{note}</div></section>'''

def page_schema(p,url):
    questions=[]
    for i,(q,a,uq,ua) in enumerate(guide(p)['items'],1):
        for lang,question,answer in [('en',q,a),('ur',uq,ua)]:
            questions.append({'@type':'Question','name':question,'inLanguage':lang,'url':url+'#faq-'+str(i),
                              'acceptedAnswer':{'@type':'Answer','inLanguage':lang,'text':answer}})
    page={'@context':'https://schema.org','@type':'WebPage','@id':url,'url':url,'inLanguage':['en','ur'],
          'name':guide(p)['title'],'mainEntity':{'@id':url+'#video'},'hasPart':questions}
    if p['profile']: page['about']={'@type':'Hospital' if p['category']=='Hospitals' else 'Person','url':p['profile']}
    if guide(p).get('link','').startswith('https://'): page['citation']=guide(p)['link']
    return page
