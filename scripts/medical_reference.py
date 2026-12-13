"""Text processing shared by the offline medical reference builders."""
import re
import unicodedata
from html.parser import HTMLParser

split_space = re.compile(r"[^a-z0-9]+")
def clean(s):
    return " ".join((s or "").split())

def norm(s):
    base = "".join(c for c in unicodedata.normalize("NFKD", s.lower()) if not unicodedata.combining(c))
    for a,b in [("haem","hem"), ("aemia","emia"), ("oed","ed"), ("oesoph","esoph"), ("paed","ped"), ("gynae","gyne"), ("ischaem","ischem"), ("diarrhoea","diarrhea"), ("melaena","melena"), ("gynaeco","gyneco"), ("pnoea","pnea"), ("coeliac","celiac"), ("tumour","tumor"), ("leuka","leuk"), ("anaesth","anesth"), ("orthopaed","orthoped"), ("oestrog","estrog"), ("'",""), ("’","")]:
        base = base.replace(a,b)
    return split_space.sub(" ", base).strip()

class Plain(HTMLParser):
    def __init__(self):
        super().__init__()
        self.parts = []
    def handle_data(self,s):
        self.parts.append(s)
    def handle_starttag(self,tag,attrs):
        if tag in ("p","h2","h3","h4","br","li","tr","div"):
            self.parts.append("\n")
        if tag == "li":
            self.parts.append("• ")
    def text(self):
        return "\n".join(clean(x) for x in "".join(self.parts).splitlines() if clean(x))
