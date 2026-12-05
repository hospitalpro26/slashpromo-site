"""Build a private, offline Slashview study file from the reviewed CMDT 2026 PDF.

Usage: python scripts/build-cmdt-2026.py personal.pdf private-study.zip
Requires PyMuPDF and SQLite with FTS4. The output contains the personal book.
"""
import argparse
import hashlib
import re
import sqlite3
import tempfile
import unicodedata
import zipfile
from pathlib import Path

import fitz

SOURCE = '41ce37d14fc0f15d284c96d524020844d91d2c09c95211546ed52e1886e1a39c'
SYSTEMS = [
 ('General medicine & prevention', [1, 2, 3, 4, 5]),
 ('Skin, eyes, ear, nose & throat', [6, 7, 8]),
 ('Pulmonology', [9]), ('Cardiovascular medicine', [10, 11, 12, 13, 14]),
 ('Hematology', [15, 16]), ('Gastroenterology & hepatology', [17, 18]),
 ('Breast, gynecology & obstetrics', [19, 20, 21, 22]),
 ('Rheumatology, immunology & allergy', [23]), ('Nephrology & urology', [24, 25, 26]),
 ('Neurology & psychiatry', [27, 28]), ('Endocrinology, metabolism & nutrition', list(range(29, 35))),
 ('Infectious diseases', list(range(35, 42))), ('Emergencies & toxicology', [42, 43]),
 ('Oncology & genetics', [44, 45]), ('Orthopedics & sports medicine', [46]),
 ('Sexual health & addiction medicine', [47, 48]),
 ('Electronic chapters & appendix', list(range(49, 54))),
 ('Front matter & alphabetic index', [0, 54]),
]
ELECTRONIC = [
 (1743, 'Anti-infective Treatment: Antibiotic, Antifungal, & Antiviral Agents'),
 (1789, 'Diagnostic Testing & Medical Decision-Making'),
 (1809, 'Information Technology in Patient Care'), (1820, 'Podiatric Disorders'),
 (1843, 'Therapeutic Drug Monitoring, Laboratory Reference Intervals & Specimen Collection'),
]

def tidy(text):
    return ' '.join(unicodedata.normalize('NFC', text).replace('\x07','').replace('\xad','').split())

def chapters(doc):
    rows = [(0, 1, 'Front matter & Year in Review')]
    for page in doc[5:8]:
        for match in re.finditer(r'(?m)^\s*(\d{1,2})\.\s+([^\d]*?)\t\s*\n(\d+)\s*$', page.get_text()):
            n, name, folio = match.groups()
            rows.append((int(n), int(folio) + 38, tidy(name)))
    assert [r[0] for r in rows] == list(range(49)), rows
    for no, page, _ in rows[1:]:
        spans = [s for b in doc[page-1].get_text('dict',flags=fitz.TEXTFLAGS_DICT & ~fitz.TEXT_PRESERVE_IMAGES)['blocks']
                 for l in b.get('lines',[]) for s in l['spans']]
        assert any(s['size'] > 85 and s['text'].strip() == str(no) for s in spans), (no,page)
    return rows + [(49+i,p,n) for i,(p,n) in enumerate(ELECTRONIC)] + [(54,1871,'Alphabetical index')]

def digest(path):
    with open(path,'rb') as stream:
        return hashlib.file_digest(stream,'sha256').hexdigest()

def lines(page):
    flags = fitz.TEXTFLAGS_DICT & ~fitz.TEXT_PRESERVE_IMAGES
    rows = []
    for block in page.get_text('dict',flags=flags)['blocks']:
        for line in block.get('lines',[]):
            spans = [s for s in line['spans'] if s['text'].strip()]
            if not spans or line['dir'][0] < .99: continue
            main = max(spans,key=lambda s:len(s['text'].strip()))
            # Use the text font's box. Decorative arrows have oversized ascenders.
            raw = ''.join(s['text'] for s in line['spans'])
            text = tidy(raw)
            if raw.rstrip().endswith('\xad'): text += '\xad'
            if text:
                rows.append((main, text, line, block['number']))
    return rows

def classify(main, text):
    size, color, font = main['size'], main['color'], main['font']
    if 23 <= size <= 25 and color == 0x5b73b8: return 'chapter'
    if 9.8 <= size <= 10.3 and color==0x584090 and 'Bold' in font: return 'section'
    if size >= 10.4 and 'MyriadPro' in font:
        if color in (0x9e270e,0x83ae) or color == 0xffffff and 'Semibold' in font: return 'topic'
        if color in (0x1d398d,0xb97c0e): return 'section'
    return 'body' if 8.65 <= size <= 9.4 and (font.startswith('MinionPro') or font=='MyriadPro-Regular' and color==0x231f20) else ''

def make_package(pdf, pack):
    if digest(pdf) != SOURCE: raise ValueError('Select the reviewed 1,967-page CMDT 2026 PDF.')
    doc = fitz.open(pdf)
    ranges = chapters(doc)
    assert len(doc)==1967 and len(ranges)==55
    with tempfile.TemporaryDirectory() as temp:
        dbpath = Path(temp)/'study.db'
        db = sqlite3.connect(dbpath)
        db.executescript("""
        PRAGMA user_version=1;
        CREATE TABLE systems(id INTEGER PRIMARY KEY,title TEXT NOT NULL);
        CREATE TABLE chapters(id INTEGER PRIMARY KEY,system INTEGER NOT NULL,title TEXT NOT NULL,first INTEGER NOT NULL,last INTEGER NOT NULL);
        CREATE TABLE topics(id INTEGER PRIMARY KEY,chapter INTEGER NOT NULL,title TEXT NOT NULL,page INTEGER NOT NULL);
        CREATE TABLE sections(id INTEGER PRIMARY KEY,topic INTEGER NOT NULL,title TEXT NOT NULL,page INTEGER NOT NULL,notes TEXT NOT NULL);
        CREATE TABLE pages(id INTEGER PRIMARY KEY,chapter INTEGER NOT NULL,label TEXT NOT NULL);
        CREATE VIRTUAL TABLE page_search USING fts4(text,tokenize=unicode61);
        CREATE VIRTUAL TABLE topic_search USING fts4(title,section,tokenize=unicode61);
        CREATE INDEX by_chapter ON topics(chapter,id);
        CREATE INDEX by_topic ON sections(topic,id);
        """)
        for i,(name,_) in enumerate(SYSTEMS): db.execute('INSERT INTO systems VALUES(?,?)',(i,name))
        tid=sid=0
        for ci,(ch,first,name) in enumerate(ranges):
            last = ranges[ci+1][1]-1 if ci+1<len(ranges) else len(doc)
            sysid=next(i for i,(_,ids) in enumerate(SYSTEMS) if ch in ids)
            db.execute('INSERT INTO chapters VALUES(?,?,?,?,?)',(ch,sysid,name,first,last))
            current=None
            pending=None
            body=[]
            def flush():
                nonlocal sid,pending,body
                if pending is None: return
                notes='\n\n'.join(x[1] for x in body).replace('\xad','').strip()
                if notes or pending[0] != 'Overview':
                    sid+=1
                    db.execute('INSERT INTO sections VALUES(?,?,?,?,?)',(sid,tid,*pending,notes))
                pending=None;body=[]
            def topic(t,p):
                nonlocal tid,current,pending
                flush()
                tid+=1
                db.execute('INSERT INTO topics VALUES(?,?,?,?)',(tid,ch,t,p))
                current=t;pending=('Overview',p)
            for p in range(first,last+1):
                page=doc[p-1]; rows=lines(page)
                label=page.get_label() or str(p)
                if 49<=ch<=53: label=f'e{ch-48}-{p-first+1}'
                db.execute('INSERT INTO pages VALUES(?,?,?)',(p,ch,label))
                fulltext=page.get_text().replace('\xad\n','').replace('\xad','')
                db.execute('INSERT INTO page_search(docid,text) VALUES(?,?)',(p,fulltext))
                if ch in (0,54):
                    starts={1:'Cover and title pages',6:'Contents',10:'Authors',18:'Preface',21:'Year in Review'}
                    if ch==54:
                        for main,txt,_,_ in sorted(rows,key=lambda r:r[2]['bbox'][0]):
                            if re.fullmatch('[A-Z]',txt) and main['font']=='MinionPro-Bold':
                                topic('Index · '+txt,p)
                        continue
                    if p in starts or current is None:topic(starts.get(p,name),p)
                    continue
                # The printed columns alternate left margins on recto and verso pages.
                split=276 if p%2 else 246
                columns=[[],[]]
                electronic_title=[]
                for main,text,line,block in rows:
                    x,y,_,_=main['bbox']
                    if y<36 or y>690:continue
                    kind=classify(main,text)
                    if kind=='chapter':
                        if ch>=49:electronic_title.append((y,x,text))
                        continue
                    if not kind:continue
                    columns[int(x>=split)].append([y,x,kind,text,block,main['color'],line['bbox'][3]])
                if electronic_title:
                    topic(' '.join(t for _,_,t in sorted(electronic_title)),p)
                for col in columns:
                    col.sort(key=lambda r:(round(r[0],1),r[1]))
                    j=0
                    while j<len(col):
                        y,x,kind,t,b,color,bottom=col[j];j+=1
                        if kind in ('topic','section'):
                            # Wraps must have the same color and sit on the next baseline.
                            while j<len(col):
                                ny,_,nk,nt,_,nc,_=col[j]
                                if nk!=kind or nc!=color or ny-y>15 or nt.startswith(('º','»')) or re.match(r'^(?:[A-Z]|[0-9]+)\.\s',nt):break
                                t+=' '+nt;y=ny;j+=1
                            t=tidy(t.lstrip('º» ▪■\t')).strip()
                            if not t:continue
                            if kind=='topic':topic(t,p)
                            else:
                                if current is None:topic(name,p)
                                flush();pending=(t,p)
                        else:
                            if current is None:topic(name,p)
                            if pending is None:pending=('Overview',p)
                            block=(p,int(x>=split),b)
                            if body and body[-1][0]==block:
                                prev=body[-1][1]
                                body[-1]=(block,prev+('' if prev.endswith(('-','\xad')) else ' ')+t)
                            else:body.append((block,t))
            flush()
            if current is None:topic(name,first);flush()
        db.execute("""INSERT INTO topic_search(docid,title,section)
        SELECT t.id,t.title,coalesce(group_concat(s.title,' '),'') FROM topics t LEFT JOIN sections s ON t.id=s.topic GROUP BY t.id""")
        db.execute("INSERT INTO page_search(page_search) VALUES('optimize')")
        db.execute("INSERT INTO topic_search(topic_search) VALUES('optimize')")
        db.commit()
        assert db.execute('PRAGMA integrity_check').fetchone()==('ok',)
        print('Systems/chapters/topics/sections/pages:',*[db.execute('SELECT count(*) FROM '+table).fetchone()[0] for table in ['systems','chapters','topics','sections','pages']])
        db.close()
        with zipfile.ZipFile(pack,'w') as z:
            z.write(pdf,'original.pdf',compress_type=zipfile.ZIP_STORED)
            z.write(dbpath,'study.db',compress_type=zipfile.ZIP_DEFLATED,compresslevel=5)
        print('Database bytes and SHA-256:',dbpath.stat().st_size,digest(dbpath))
        print('Package bytes:',pack.stat().st_size)

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('pdf',type=Path);parser.add_argument('pack',type=Path)
    args=parser.parse_args();make_package(args.pdf,args.pack)
