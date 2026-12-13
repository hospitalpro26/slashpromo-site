#!/usr/bin/env python3
"""Build the optional English packs. Python 3.12 and orjson. See android/lexicon."""
from pathlib import Path
from collections import Counter,defaultdict
import bz2,hashlib,gzip,re,sys,sqlite3,unicodedata,orjson as js,json,tempfile,os
root=Path(__file__).resolve().parent.parent
src=Path(sys.argv[1]).resolve()
dest=root/'android/lexicon'
raw=root/'android/app/src/main/res/raw'
sources={
'English.gz':'4d03b6cba283744756c57ff661c2c6cbfe34fcf8ff513a966576cf7d97e91a99',
'Urdu.gz':'a4cb8cf507a61dee879695deb795d123066a6523d44fc40d6b98a029a3bc0e1e',
'eng_sentences_detailed.bz2':'e6e5569bfd078aed816ad7670333e4241b59373014a39783a347d232e7b4d7f3',
'urd_sentences_detailed.bz2':'871ad465167baa731cf9b541f1041958d48df60d5811edd3da2b46ae173548e1',
'eng-urd_links.bz2':'08a9482e6bb93c1ddea249fa54189c2ee8a1df8b0b20b7ab59bc96552c9d9b0a'}
def sha(path):
 with path.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
for file,pin in sources.items():
 assert sha(src/file)==pin,file
def norm(s):
 return ' '.join(''.join(c for c in unicodedata.normalize('NFKD',s.lower().replace('’',"'")) if not unicodedata.combining(c)).split())
def clean(s):return ' '.join(s.replace('\u200e','').replace('\u200f','').split())
def unique(seq,n):return list(dict.fromkeys(seq))[:n]
def rows(file):
 with bz2.open(src/(file+'.bz2'),'rt') as f:
  for line in f:yield line.rstrip('\n').split('\t')
def words(lang):
 with gzip.open(src/(lang+'.gz')) as f:
  for l in f:yield js.loads(l)
def meaningful(s):
 return s.get('glosses') and not s.get('form_of') and not s.get('alt_of') and not set(s.get('tags',[])).intersection(['form-of','alt-of','misspelling','no-gloss','plural-of','nonstandard-form'])
def english(s):
 return re.fullmatch(r"[a-z][a-z0-9' -]{0,64}",s) and not re.search(r"\d{4}|[ -]$|--",s)
# Keep non-quotation usage examples and exclude identifying or inappropriate game prompts.
exclude=re.compile(r'(?i)\b(?:fuck\w*|rape[ds]?|porn\w*|sex\w*|vagin\w*|penis|masturb\w*|naked|cunt|bitch\w*|shit\w*|dick|fag\w*|nigg\w*|kill\w*|murder\w*|suicid\w*|bomb\w*|pistol|gun\w*|asshole|bastard|obscene|racist|terroris\w*)\b|https?:|www\.|@|[{}<>]|\d{5}')
def good(s):return 14<=len(s)<=180 and not exclude.search(s) and 4<=len(s.split())<=30 and s[-1] in ".?!’”"
def parse():
 urdu=defaultdict(list)
 for w in words('Urdu'):
  if w['pos'] not in ('noun','verb','adj','adv','conj','intj','pron','num','prep','phrase'):continue
  for sense in w['senses']:
   if not meaningful(sense):continue
   g=sense['glosses'][-1]
   if '(' in g or len(g)>52:continue
   for value in re.split(r', |; ',g):
    k=norm(re.sub('^to ','',value) if w['pos']=='verb' else value)
    if english(k) and len(k)>1 and len(k.split())<=3 and re.search('[؀-ۿ]',w['word']):urdu[k].append([w['word'],w['pos']])
 (src/'reverse.json').write_bytes(js.dumps(urdu))
 out=(src/'entries.jsonl').open('wb')
 aliases=(src/'aliases.jsonl').open('wb')
 for w in words('English'):
  pos=w['pos'];title=w['word'];key=norm(title)
  if not english(key) or pos not in ('noun','adj','verb','adv','phrase','intj','prep_phrase','proverb','pron','prep','contraction','num','conj','det','particle','article','postp'):continue
  senses=[];related=defaultdict(list)
  for s in w['senses']:
   if not meaningful(s):
    for target in s.get('form_of',[])+s.get('alt_of',[]):
     k=norm(target['word'])
     if k!=key and english(k):aliases.write(js.dumps([key,k])+b'\n')
    continue
   gloss=clean(s['glosses'][-1])
   if len(gloss)<2 or len(gloss)>620 or '{{' in gloss or '}}' in gloss or re.match('(?i)(plural|past tense|present participle|abbreviation|initialism|alternative (spelling|form)|misspelling|acronym|simple past) of ',gloss):continue
   tags=[t.replace('-',' ') for t in s.get('tags',[]) if t not in ('not-comparable','comparable','usually','often','sometimes','broadly','with','especially','intransitive-or-transitive','in-particular','derived','informal-terms') and len(t)<26]
   if 'idiomatic' in tags:tags.remove('idiomatic');tags.insert(0,'idiom')
   ex=unique((clean(e['text']) for e in s.get('examples',[]) if e.get('type')=='example' and e.get('text') and good(e['text'])),2)
   if not any(d[0]==gloss for d in senses):senses.append([gloss,', '.join(tags[:3]),ex])
   for field in ('synonyms','antonyms'):related[field].extend(s.get(field,[]))
  if not senses:continue
  obj={'p':pos,'s':senses[:12]}
  for field in ('synonyms','antonyms','derived','related'):
   names=unique((x['word'] for x in related[field]+w.get(field,[]) if x.get('word') and len(x['word'])<=36 and x['word'].lower()!=key and not exclude.search(x['word'])),7)
   if names:obj[dict(synonyms='y',antonyms='a',derived='d',related='r')[field]]=names
  forms=[]
  for x in w.get('forms',[]):
   f=x.get('form','');t=x.get('tags',[])
   if not f or len(f)>48 or norm(f)==key or not english(norm(f)) or set(t).intersection(['obsolete','rare','archaic','alternative','misspelling','nonstandard','canonical']):continue
   if set(t).intersection(['past','plural','participle','third-person','comparative','superlative']):
    if f not in forms:forms.append(f)
    aliases.write(js.dumps([norm(f),key])+b'\n')
  if forms:obj['f']=forms[:6]
  ipa={}
  for item in w.get('sounds',[]):
   if 'ipa' not in item or len(item['ipa'])>78:continue
   tags=item.get('tags',[])
   loc='UK' if 'Received-Pronunciation' in tags or 'UK' in tags else 'US' if 'General-American' in tags or 'US' in tags else 'IPA'
   ipa.setdefault(loc,item['ipa'])
  if ipa:obj['i']=[a+' '+b for a,b in ipa.items() if len(ipa)==1 or a!='IPA']
  origin=clean(w.get('etymology_text',''))
  if len(origin)>230:origin=origin.split('. ')[0]+'.'
  if 12<=len(origin)<=230 and not re.search(r'\{\{|\[\[|https?:|\^\(|[Tt]his etymology',origin):obj['o']=origin
  ur=[[x['word'],x.get('sense','')[:100]] for x in w.get('translations',[]) if x.get('code')=='ur' and x.get('word') and re.search('[؀-ۿ]',x['word'])]
  if ur:obj['u']=ur[:8]
  out.write(js.dumps([key,title,obj])+b'\n')
 out.close();aliases.close()
 print('parsed English and Urdu',flush=True)
def corpus():
 ur={r[0]:[r[2],r[3],r[0]] for r in rows('urd_sentences_detailed') if len(r)>=4 and r[3]!='\\N' and len(r[2])<220 and re.search('[؀-ۿ]',r[2])}
 links={k:ur[v] for k,v in rows('eng-urd_links') if v in ur}
 words=Counter();sample={};paired={}
 for r in rows('eng_sentences_detailed'):
  if len(r)<4 or r[3]=='\\N':continue
  n,_,s,user=r[:4]
  if not good(s):continue
  keys=set(re.findall(r"(?<![A-Za-z'-])[a-zA-Z]+(?:['-][a-zA-Z]+)*(?![A-Za-z'-])",s.lower()))
  record=[s,user,n]
  for k in keys:
   words[k]+=1
   if n in links:
    if k not in paired or len(s)<len(paired[k][0]):paired[k]=record+links[n]
   elif k not in sample or abs(len(s)-51)<abs(len(sample[k][0])-51):sample[k]=record
 (src/'corpus.json').write_bytes(js.dumps([words,sample,paired]))
 print('indexed Tatoeba',len(words),len(paired),flush=True)
if __name__=='__main__' and 'prepare' in sys.argv:
 from multiprocessing import Process
 ps=[Process(target=f) for f in [corpus,parse]]
 for p in ps:p.start()
 for p in ps:p.join();assert p.exitcode==0

def build():
 freq,samples,paired=js.loads((src/'corpus.json').read_bytes())
 reverse=js.loads((src/'reverse.json').read_bytes())
 entries=defaultdict(list)
 for line in (src/'entries.jsonl').open('rb'):
  key=js.loads(line)[0]
  entries[key].append(line)
 # Keep forms in the same download as the definition they resolve to.
 forms=defaultdict(list);seen=set()
 for line in (src/'aliases.jsonl').open('rb'):
  alias,target=js.loads(line)
  if target in entries and alias!=target and (alias,target) not in seen:
   forms[target].append(alias);seen.add((alias,target))
 del seen
 def record(key):
  records=[js.loads(line) for line in entries[key]]
  records.sort(key=lambda w:(w[1]!=key,w[1].isupper(),all('obsolete' in s[1] or 'archaic' in s[1] for s in w[2]['s'])))
  title=records[0][1];groups=[];pos=set()
  for _,name,g in records:
   if name!=title:g['name']=name
   if g.get('o','').startswith('Etymology tree'):del g['o']
   groups.append(g)
   pos.add(g['p'])
  item={'g':groups}
  rel=unique((u for u,p in reverse.get(key,[]) if p in pos),7)
  if rel:item['ur']=rel
  sample=paired.get(key) or samples.get(key)
  if sample:item['sample']=sample
  return key,title,js.dumps(item).decode(),int('ur' in item or any(g.get('u') for g in groups)),int(bool(sample) or any(s[2] for g in groups for s in g['s'])),int(bool(key in paired)),sum(len(g['s']) for g in groups)
 def letters(n):
  return (letters(n//26-1) if n>=26 else '')+chr(97+n%26)
 catalog=[]
 def make(batch,common=False):
  with tempfile.TemporaryDirectory() as tmp:
   path=Path(tmp)/'pack.db'
   db=sqlite3.connect(path)
   db.executescript('''
   PRAGMA journal_mode=OFF; PRAGMA synchronous=OFF; PRAGMA user_version=1;
   CREATE TABLE entries(id INTEGER PRIMARY KEY,title TEXT NOT NULL,body TEXT NOT NULL);
   CREATE TABLE lookup(term TEXT PRIMARY KEY,id INTEGER NOT NULL) WITHOUT ROWID;
   CREATE TABLE forms(spelling TEXT,base TEXT, PRIMARY KEY(spelling,base)) WITHOUT ROWID;
   ''')
   db.executemany('INSERT INTO entries VALUES (?,?,?)',((i,r[1],r[2]) for i,r in enumerate(batch)))
   db.executemany('INSERT INTO lookup VALUES (?,?)',((r[0],i) for i,r in enumerate(batch)))
   db.executemany('INSERT INTO forms VALUES (?,?)',sorted((a,r[0]) for r in batch for a in forms[r[0]]))
   db.commit()
   assert db.execute('pragma integrity_check').fetchone()[0]=='ok'
   db.close()
   data=path.read_bytes()
   compressed=gzip.compress(data,compresslevel=6,mtime=0)
   if len(compressed)>2800000:
    make(batch[:len(batch)//2],common);make(batch[len(batch)//2:],common);return
   digest=hashlib.sha256(data).hexdigest()
   key='part'+letters(len(catalog))
   label=batch[0][0][:3].strip().upper()+'… – '+batch[-1][0][:3].strip().upper()+'…'
   if common:label='Everyday English · '+str(1+len(catalog))
   file=key+'-'+digest[:12]+'.db.gz'
   (dest/file).write_bytes(compressed)
   catalog.append(dict(key=key,title=label,common=common,file=file,sha256=digest,
      bytes=len(compressed),size=len(data),count=len(batch),start=batch[0][0],end=batch[-1][0],
      **{field:sum(r[i] for r in batch) for i,field in enumerate(['urdu','examples','paired','senses'],3)}))
   print(key,label,len(batch),len(compressed),flush=True)
 deck=set(line.split('|')[0] for line in (raw/'english_study.txt').read_text().splitlines())
 core=set(sorted((k for k in freq if k in entries and not exclude.search(k)),key=lambda k:(-freq[k],k))[:5500])|deck
 assert deck<=entries.keys(),deck-entries.keys()
 make([record(k) for k in sorted(core)],True)
 batch=[];size=0
 for k in sorted(entries.keys()-core):
  row=record(k)
  batch.append(row);size+=len(row[2])+90+28*len(forms[k])
  if size>=7500000:make(batch);batch=[];size=0
 if batch:make(batch)
 totals={k:sum(p[k] for p in catalog) for k in ['bytes','size','count','senses','urdu','examples','paired']}
 print(totals,flush=True)
 assert totals['count']==len(entries)>=500000
 (raw/'english_dictionary.json').write_text(json.dumps(catalog,indent=2,ensure_ascii=False)+'\n')
if __name__=='__main__' and 'prepare' not in sys.argv:build()
