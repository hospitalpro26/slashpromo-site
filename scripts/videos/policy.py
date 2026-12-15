"""Positive title and description matching for new public uploads.

Only generate pages from trusted local data and fixed text. A feed match is
a candidate, never authorization to add a person or change a directory record.
"""
import re
import hashlib
from datetime import date
from sources import norm, Hold, profile_kind, PROFILE

# Slugs are from the existing Slashcure directory. Use only the primary
# specialty and city, not qualifications, availability, phone numbers or fees.
SPECIALTIES={
    'cardiologists':'Cardiologist|Cardiology',
    'consultant-physicians':'Consultant Physician|Internal medicine',
    'dentists':'Dentist|Dentistry',
    'dermatologists':'Dermatologist|Dermatology',
    'family-physicians':'Family Physician|Family medicine',
    'gastroenterologists':'Gastroenterologist|Gastroenterology',
    'general-physicians':'General Physician|General medicine',
    'general-surgeons-laproscopic-surgeons':'General and Laparoscopic Surgeon|General Surgeon|Laparoscopic Surgeon|General surgery',
    'gynecologists-obstetricians':'Gynecologist and Obstetrician|Gynecologist|Obstetrician|Gynecology|Gynecology and Obstetrics',
    'neurophysicians':'Neurophysician|Neurologist|Neurology',
    'neurosurgeons':'Neurosurgeon|Neurosurgery',
    'orthopedic-surgeons':'Orthopedic Surgeon|Orthopedics|Orthopedic Surgery',
    'paediatric-surgeons':'Paediatric Surgeon|Paediatric surgery',
    'paediatricians':'Paediatrician|Paediatrics|Child specialist',
    'physiotherapists':'Physiotherapist|Physiotherapy',
    'psychiatrists':'Psychiatrist|Psychiatry',
    'pulmonologists':'Pulmonologist|Pulmonology|Chest specialist',
    'rheumatologists':'Rheumatologist|Rheumatology',
    'thoracic-surgeons':'Thoracic Surgeon|Thoracic surgery',
    'urologists':'Urologist|Urology',
}
TUTORIALS={
 'appointment':('Booking an appointment on Slashcure',
    'Learn how to find a doctor and request an appointment on Slashcure.',
    'سلیش کیور پر ڈاکٹر کی تلاش اور ملاقات کی درخواست کا طریقہ جانیں۔',
    ['how to book an appointment on slashcure','book an appointment on slashcure','how to book a doctor on slashcure','slashcure appointment booking','how to book appointment on slashcure']),
 'register':('Doctor registration on Slashcure',
    'A guide for doctors to join Slashcure and create their profile.',
    'ڈاکٹروں کے لیے سلیش کیور پر رجسٹریشن اور پروفائل بنانے کا طریقہ۔',
    ['how to join slashcure as a doctor','how to join slashcure as a doctor in pakistan','how to register as a doctor on slashcure','slashcure doctor registration','doctor registration on slashcure','how to create a doctor profile on slashcure','how to join slashcure as a doctor in pakistan free registration digital doctor profile']),
 'search':('Finding a doctor on Slashcure',
    'See how to search the Slashcure directory for a doctor.',
    'سلیش کیور پر ڈاکٹر تلاش کرنے کا طریقہ جانیں۔',
    ['how to find a doctor on slashcure','find a doctor on slashcure','how to search for a doctor on slashcure']),
 'hospital':('Finding hospitals on Slashcure',
    'Learn how to find a hospital listing on Slashcure.',
    'سلیش کیور پر ہسپتال تلاش کرنے کا طریقہ جانیں۔',
    ['how to find a hospital on slashcure','find hospitals on slashcure']),
 'opd':('Checking OPD times on Slashcure',
    'Learn how to check a clinic schedule on Slashcure before your visit.',
    'سلیش کیور پر او پی ڈی کے اوقات معلوم کرنے کا طریقہ جانیں۔',
    ['how to check live opd on slashcure','how to check opd timings on slashcure','slashcure live opd']),
 'video':('Video consultations on Slashcure',
    'Follow the steps for using the Slashcure video consultation feature.',
    'سلیش کیور پر ویڈیو مشاورت کا طریقہ جانیں۔',
    ['how to book a video consultation on slashcure','how to use video consultation on slashcure','slashcure video consultation','how to join a video consultation on slashcure']),
 'share':('Sharing a Slashcure profile',
    'See how to share a Slashcure doctor profile with someone else.',
    'سلیش کیور پر ڈاکٹر کا پروفائل شیئر کرنے کا طریقہ جانیں۔',
    ['how to share a slashcure profile','how to share a doctor profile on slashcure']),
 'use':('Using Slashcure',
    'An introduction to navigating the Slashcure platform.',
    'سلیش کیور استعمال کرنے کے طریقے کا تعارف۔',
    ['how to use slashcure','slashcure tutorial','slashcure platform tutorial'])
}
CITY_UR={'Sukkur':'سکھر','Khairpur':'خیرپور','Hyderabad':'حیدرآباد','Pano Aqil':'پنو عاقل',
         'Quetta':'کوئٹہ','Shikarpur':'شکارپور','Islamabad':'اسلام آباد','Karachi':'کراچی',
         'Lahore':'لاہور','Larkana':'لاڑکانہ','Ghotki':'گھوٹکی','Ratodero':'رتوڈیرو'}
NEUTRAL=set('''a an and as at by in on from the for of with to or you your us our about before how
doctor doctors hospital hospitals introduction welcome introducing meet profile digital details
see visit get more information clinic location address full schedule check opd appointments
appointment consultation consultations contact options availability times timings booking book
find view online link below here this is video short shorts youtube official channel watch subscribe
slashcure com pakistan sindh pk urdu english tutorial guide step steps learn using please click
register join registration create platform free healthcare connected care health'''.split())

def providers(directory,catalog,urls):
    known={}
    for key,kind in [('doctors','Doctors'),('hospitals','Hospitals')]:
        for row in directory[key]:
            url=row.get('externalProfile') or ''
            if profile_kind(url)!=kind: continue
            if row.get('url') not in urls: continue
            known[url]=dict(name=row['name'],category=kind,city=row['city'],local=row['url'],
                            profile=url,aliases={row['name']},links={url})
    # Reviewed redirects in the existing catalog override older directory addresses.
    for row in catalog:
        url=row['profile']
        if row.get('auto') or row['category'] not in ('Doctors','Hospitals') or profile_kind(url)!=row['category']: continue
        old=next((u for u,x in known.items() if row['local'] and x['local']==row['local']),url)
        prior=known.pop(old,None)
        if prior:
            prior['aliases'].add(row['title'])
            prior['links'].add(url)
            prior.update(profile=url)
            if prior['category']=='Doctors': prior['name']=row['title']
            known[url]=prior
        elif not row['local'] and url not in known:
            known[url]=dict(name=row['title'],category=row['category'],city=row['city'],local='',
                            profile=url,aliases={row['title']},links={url})
    return list(known.values())

def remove_phrase(text,phrase):
    return (' '+text+' ').replace(' '+phrase+' ',' ',1).strip()

def contains(text,phrase):
    return (' '+phrase+' ') in (' '+text+' ')

def links_and_words(description):
    if len(description)>5000: raise Hold('Long description')
    links=set()
    def collect(match):
        url=match.group().rstrip('.,;:)]/!?').split('?',1)[0].split('#',1)[0].rstrip('/')
        if not url.startswith('https://slashcure.com/') and url!='https://slashcure.com':
            raise Hold('Check external reference')
        links.add(url)
        return ' '
    body=re.sub(r'https?://\S+',collect,description,flags=re.I)
    return links,norm(body)

def describe_ok(words,allowed):
    # Anything outside the small set of profile/navigation words is reviewed.
    # This also holds unrecognized advice, dosages, Urdu prose and unrelated names.
    return set(words.split()) <= (NEUTRAL | set(allowed.split()))

def choose(title,description,records):
    if not title or len(title)>180 or any(c in title for c in '<>{}'):
        raise Hold('Unrecognized title')
    t=norm(title)
    t=re.sub(r' (?:shorts|short|youtube shorts)$','',t)
    links,words=links_and_words(description)
    for code,(label,desc,urdu,variants) in TUTORIALS.items():
        tutorial=re.sub(' (?:tutorial|in urdu|step by step|urdu tutorial)$','',t)
        if tutorial in variants:
            refs={'https://slashcure.com','https://slashcure.com/doctors','https://slashcure.com/hospitals'}
            if code=='register': refs.add('https://slashcure.com/register/doctor')
            if not links<=refs or not describe_ok(words,tutorial+' '+norm(label)):
                raise Hold('Review tutorial description')
            return dict(category='Tutorials',tutorial=code,title=label,topic='Slashcure tutorial',
                        city='',local='',localLabel='',profile='',description=desc,urdu=urdu,
                        keywords=norm(title)+' سلیش کیور',headline='سلیش کیور استعمال کرنے کا طریقہ')
    t=re.sub(r'(?:^slashcure(?: presents)? | (?:on )?slashcure(?: com)?(?: pakistan)?$)','',t)
    t=re.sub(r'^(?:introducing|meet your doctor|meet|doctor profile|hospital tour|introduction to) ','',t)
    t=re.sub(r' (?:profile|introduction|hospital tour|tour|overview|get all details)$','',t)
    matches=[]
    for provider in records:
        kind=provider['category']
        names={norm(x) for x in provider['aliases']}
        if kind=='Doctors': names|={n.removeprefix('prof ') for n in names}
        name=next((n for n in sorted(names,key=len,reverse=True) if contains(t,n)),None)
        if not name: continue
        city=norm(provider['city'])
        direct=bool(links & provider['links'])
        if not links <= (provider['links'] | {'https://slashcure.com'}): continue
        if not (direct or contains(t,city)): continue
        if kind=='Doctors' and len(name.removeprefix('prof ').removeprefix('dr ').split())<2 and not direct: continue
        rest=remove_phrase(t,name)
        rest=remove_phrase(rest,city)
        rest=re.sub(r'\b(?:in|at|pakistan|sindh|consultant|senior)\b','',rest)
        rest=' '.join(rest.split())
        specialty=PROFILE.fullmatch(provider['profile'])[1]
        topics=SPECIALTIES.get(specialty,'').split('|') if kind=='Doctors' else ['Hospital']
        if not topics[0]: continue
        forms={norm(x) for x in topics}
        forms|={x.replace(' and ',' ') for x in forms}
        if rest and rest not in forms: continue
        if not describe_ok(words,' '.join([name,city,' '.join(forms),'consultant senior'])): continue
        matches.append((provider,topics))
    if len(matches)!=1:
        raise Hold('Review topic, provider, city or profile link')
    provider,topics=matches[0]
    return dict(provider=provider,topics=topics)

def profile_page(selected,proof):
    provider,topics=selected['provider'],selected['topics']
    name,city=provider['name'],provider['city']
    ur_city=CITY_UR.get(city,city)
    if provider['category']=='Hospitals':
        label='Hospital'
        desc=f'Explore {name} in {city}. Open the hospital page on Slashcure for current OPD and location details.'
        ur=f'{ur_city} میں واقع {name} کا تعارف۔ او پی ڈی کے اوقات اور پتے کے لیے سلیش کیور دیکھیں۔'
    else:
        label=next((x for x in topics if contains(proof,norm(x)) or contains(proof,norm(x).replace(' and ',' '))),None)
        if not label: raise Hold('Specialty not confirmed on profile')
        desc=f'Meet {name} in {city}. See the {label.lower()} profile on Slashcure for current consultation options.'
        ur=f'{ur_city} میں {name} کا تعارف۔ مشاورت کی تازہ معلومات کے لیے سلیش کیور پر پروفائل دیکھیں۔'
    return dict(title=name,category=provider['category'],topic=label,city=city,
                profile=provider['profile'],local=provider['local'],
                localLabel='View local listing' if provider['local'] else '',
                description=desc,urdu=ur,headline=ur,keywords=ur_city+' '+' '.join(topics))

def complete(page,video,short,existing):
    day=date.fromisoformat(video['date'])
    if any(p['title']==page['title'] for p in existing):
        suffix=day.strftime('%d %b %Y')
        page['title']+=' · '+suffix
        page['description']+=' Video published '+suffix+'.'
        if any(p['title']==page['title'] for p in existing):
            raise Hold('Check repeated topic on the same date')
    slug=re.sub('[^a-z0-9]+','-',page['title'].lower()).strip('-')[:68].strip('-')
    if not slug: raise Hold('No slug')
    suffix=hashlib.sha256(video['id'].encode('ascii')).hexdigest()[:8]
    return dict(page,slug=slug+'-'+suffix,auto=True,
                short=short,videos=[video])
