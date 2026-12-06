"""Build the private Davidson 24 reader pack from the owner's PDF. Requires PyMuPDF."""
import argparse
from bisect import bisect_right
from collections import Counter, defaultdict
import hashlib
import json
from pathlib import Path
import re
import sqlite3
import unicodedata
import zipfile
import fitz

SYSTEMS = [
    ('Foundations and prescribing', [1, 2, 5]), ('Genetics and immunology', [3, 4]),
    ('Infectious diseases, HIV and sexual health', [6, 13, 14, 15]), ('Oncology and palliative care', [7, 8]),
    ('Emergency and critical care', [9, 10, 11, 12]), ('Cardiovascular medicine', [16]),
    ('Respiratory medicine', [17]), ('Nephrology and urology', [18]),
    ('Endocrinology, metabolism and diabetes', [19, 20, 21, 22]), ('Gastroenterology and hepatology', [23, 24]),
    ('Haematology and transfusion', [25]), ('Rheumatology and bone disease', [26]), ('Dermatology', [27]),
    ('Neurology and stroke', [28, 29]), ('Ophthalmology', [30]), ('Psychiatry', [31]),
    ('Maternal, adolescent and older adult medicine', [32, 33, 34]), ('Reference and front matter', [0, 35, 36])
]
PAGES = 1428
FOLIO = re.compile(r'^(\d{1,4}|[ivxlcdm]+)\s+[\ue000-\uf8ff]|[\ue000-\uf8ff]\s+(\d{1,4}|[ivxlcdm]+)$', re.I)
# Private-use ligatures differ between the source chapters. Use characteristic words in each page.
LIG = r'[\ue01c-\ue01f]'
HINTS = {'fi': ['rst','eld','ndings','brosis','ciency','brillation','cation','cant','cult','ed'],
         'fl': ['uid','ow','amm','uoro','uence','uenz','atten','utter','ushing','ect','ex']}
def ligatures(raw):
    source = unicodedata.normalize('NFKC',raw)
    votes = defaultdict(Counter)
    for replacement, suffixes in HINTS.items():
        for match in re.finditer('('+LIG+')(?:'+'|'.join(suffixes)+')',source.lower()):
            votes[match[1]][replacement] += 1
    table={ord(glyph): scores.most_common(1)[0][0] for glyph,scores in votes.items()}
    return table

def searchable(raw,table):
    source=unicodedata.normalize('NFKC',raw).translate(table)
    source=re.sub(r'[\ue026\ue027]','-',source)
    return re.sub(r'[\ue000-\uf8ff]',' ',source)
def fold(text):
    return ' '.join(re.findall(r'[^\W_]+',unicodedata.normalize('NFKC',text).casefold()))
def roman(n):
    answer=''
    for val,letter in [(10,'x'),(9,'ix'),(5,'v'),(4,'iv'),(1,'i')]:
        while n>=val: n-=val;answer+=letter
    return answer

def build(pdf,dest):
    dest.mkdir(parents=True,exist_ok=True)
    dbfile=dest/'study.db'
    if dbfile.exists(): raise ValueError('Choose a fresh output folder.')
    doc=fitz.open(pdf)
    assert doc.page_count==PAGES and '24th Edition' in doc[3].get_text()
    toc=doc.get_toc()
    chapters={0:('Front matter',1),36:('Printed alphabetical index',next(p for l,t,p in toc if l==1 and t=='Index'))}
    for level,title,page in toc:
        m=re.fullmatch(r'(\d+) (.+)',title)
        if level==2 and m and page>0:chapters[int(m[1])]=(m[2],page)
    assert sorted(chapters)==list(range(37))
    starts=[chapters[i][1] for i in range(37)]
    assert starts==sorted(set(starts))
    db=sqlite3.connect(dbfile)
    db.executescript("""
        CREATE TABLE systems(id INTEGER PRIMARY KEY,title TEXT);
        CREATE TABLE chapters(id INTEGER PRIMARY KEY,system INTEGER,title TEXT,first INTEGER,last INTEGER);
        CREATE TABLE topics(id INTEGER PRIMARY KEY,chapter INTEGER,title TEXT,context TEXT,page INTEGER,col INTEGER,y REAL);
        CREATE TABLE pages(id INTEGER PRIMARY KEY,chapter INTEGER,label TEXT);
        CREATE INDEX topic_page ON topics(chapter,page,id);
        CREATE INDEX topic_az ON topics(title COLLATE NOCASE);
        CREATE VIRTUAL TABLE topic_search USING fts4(title,tokenize=unicode61);
        CREATE VIRTUAL TABLE page_search USING fts4(body,tokenize=unicode61);
    """)
    for system,(title,ids) in enumerate(SYSTEMS,1):
        db.execute('INSERT INTO systems VALUES(?,?)',(system,title))
        for i in ids:db.execute('INSERT INTO chapters VALUES(?,?,?,?,?)',(i,system,*chapters[i],starts[i+1]-1 if i<36 else PAGES))
    anchors=defaultdict(list)
    for i,(title,page) in chapters.items():anchors[page].append((i,title,'',True))
    hierarchy={}
    for level,title,page in toc:
        if page<1:continue
        chap=bisect_right(starts,page)-1
        hierarchy={l:v for l,v in hierarchy.items() if l<level}
        parent=next((v[1] for l,v in sorted(hierarchy.items(),reverse=True) if l>=3 and v[0]==chap),'')
        hierarchy[level]=(chap,title)
        if level>=3 or (chap==0 and level<=2 and page<=21):
            anchors[page].append((chap,title.strip(),parent,False))
    labels={}
    for page_no,page in enumerate(doc,1):
        chapter=bisect_right(starts,page_no)-1
        blocks=page.get_text('dict',flags=fitz.TEXT_PRESERVE_WHITESPACE|fitz.TEXT_PRESERVE_LIGATURES)['blocks']
        entries=[];raw=[]
        for b in blocks:
            prior=None
            for line in b.get('lines',[]):
                text=''.join(s['text'] for s in line['spans']).strip()
                if not text:continue
                x,y,right,bottom=line['bbox']
                if y<30:
                    m=FOLIO.search(text)
                    if m:labels[page_no]=m[1] or m[2]
                raw.append(text)
                if y>=31:
                    entries.append((text,x,y,right))
                    if prior:entries.append((prior[0]+' '+text,prior[1],prior[2],max(right,prior[3])))
                prior=(text,x,y,right)
            raw.append('')
        raw='\n'.join(raw)
        table=ligatures(raw)
        search=searchable(raw,table)
        entries=[(fold(searchable(t,table)),x,y,r) for t,x,y,r in entries]
        search=re.sub(r'(?<=\w)-\s*\n(?=[a-z])','',search)
        db.execute('INSERT INTO page_search(docid,body) VALUES(?,?)',(page_no,search))
        seen=set()
        for chap,title,parent,is_chapter in anchors[page_no]:
            key=(title.casefold(),parent.casefold())
            if key in seen:continue
            seen.add(key)
            target=fold(title);column=0;anchor=0.0
            for text,x,y,right in entries:
                if text==target and not is_chapter:
                    column=1 if right<=page.rect.width*.54 else 2 if x>=page.rect.width*.46 else 0
                    anchor=y/page.rect.height
                    break
            row=db.execute('INSERT INTO topics(chapter,title,context,page,col,y) VALUES(?,?,?,?,?,?)',(chap,title,parent,page_no,column,anchor))
            db.execute('INSERT INTO topic_search(docid,title) VALUES(?,?)',(row.lastrowid,title+' '+parent))
    # The PDF interleaves unpaginated extra MCQs. Use the page headers for print navigation.
    labels[1]='Cover'
    for n in range(2,22):labels.setdefault(n,roman(n-1))
    for n in range(22,PAGES+1):
        if n in labels:continue
        if n in starts and n+1 in labels and labels[n+1].isdigit():labels[n]=str(int(labels[n+1])-1)
        elif 'intentionally left blank' in doc[n-1].get_text().lower() and labels.get(n-1,'').isdigit():labels[n]=str(int(labels[n-1])+1)
        else:labels[n]='PDF '+str(n)
    assert sorted(int(v) for v in labels.values() if v.isdigit())==list(range(1,1358))
    for n,label in labels.items():db.execute('INSERT INTO pages VALUES(?,?,?)',(n,bisect_right(starts,n)-1,label))
    assert db.execute('PRAGMA integrity_check').fetchone()==('ok',)
    assert db.execute('SELECT count(*) FROM topics').fetchone()[0]>5000
    db.commit();db.execute('VACUUM');db.close()
    pack=dest/'Davidson-24-Slashview.zip'
    with zipfile.ZipFile(pack,'w',compression=zipfile.ZIP_DEFLATED,compresslevel=6,allowZip64=False) as z:
        for name,file in [('original.pdf',pdf),('study.db',dbfile)]:
            info=zipfile.ZipInfo(name,(2023,1,1,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED
            z.writestr(info,file.read_bytes(),compresslevel=6)
    print(json.dumps({k:{'bytes':v.stat().st_size,'sha256':hashlib.sha256(v.read_bytes()).hexdigest()}
                      for k,v in [('pdf',pdf),('db',dbfile),('zip',pack)]},indent=2))
if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('pdf',type=Path);parser.add_argument('output',type=Path)
    args=parser.parse_args();build(args.pdf,args.output)
