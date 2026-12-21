import assert from "node:assert/strict";
import {readFileSync} from "node:fs";

const text=file=>readFileSync(file,"utf8");
const db=JSON.parse(text("assets/directory.json"));
const origin="https://slashpromo.com";
const pages=new Map([...text("sitemap.xml").matchAll(/<loc>([^<]+)<\/loc><lastmod>([^<]+)<\/lastmod>/g)].map(m=>[m[1],m[2]]));
const map=JSON.parse(text("ai-map.json"));
assert.equal(map.pages.length,map.total_urls);
assert.equal(map.pages.length,pages.size);
assert.deepEqual(new Map(map.pages.map(p=>[p.url,p.lastmod])),pages);
const inventory=new Set(text("llms-full.txt").match(/https:\/\/slashpromo\.com\/[^\s]*/g));
for(const url of pages.keys())assert(inventory.has(url),"Missing URL from inventory "+url);
const links=db.doctors.map(d=>d.externalProfile).filter(url=>/\/dr-[a-z-]+$/.test(url));
assert.equal(new Set(links).size,links.length,"A personal profile was assigned more than once");
const routes={
 "dr-muhammad-ali":["karachi","pulmonologists","doctors/karachi/pulmonologists"],
 "dr-bakhtawar-bilal-soomro":["khairpur","consultant-physicians","doctors/khairpur"],
 "dr-fayyaz-ahmed":["shikarpur","general-physicians","shikarpur/doctors"],
 "dr-fazalullah-mahar":["shikarpur","orthopedic-surgeons","shikarpur/doctors"],
 "dr-shahila-simair":["pano-aqil","physiotherapists","doctors/pano-aqil/physiotherapists"],
 "dr-sajjad-sarwar":["sukkur","orthopedic-surgeons","doctors/sukkur/orthopedic-surgeons","hospitals/sukkur/river-city-hospital"],
 "dr-hammad-hussain":["sukkur","physiotherapists","doctors/sukkur/physiotherapists"],
 "dr-sherish-pt":["sukkur","physiotherapists","doctors/sukkur/physiotherapists"],
 "dr-salman-wahid":["khairpur","general-surgeons-laproscopic-surgeons","doctors/khairpur"],
 "dr-muhammad-umer":["islamabad","general-physicians"]
};
for(const [slug,[city,branch,...related]] of Object.entries(routes)){
 const path="/doctors/"+city+"/"+slug+"/";
 const records=db.doctors.filter(d=>d.url===path);
 assert.equal(records.length,1,path);
 const [d]=records;
 assert.equal(d.externalProfile,"https://slashcure.com/"+branch+"/"+(city==="pano-aqil"?"panoaqil":city)+"/"+slug);
 const html=text(path.slice(1)+"index.html");
 assert(html.includes("<h1>"+d.name+"</h1>") && html.includes('href="'+d.externalProfile+'"'),path);
 const graph=JSON.parse(html.match(/<script type="application\/ld\+json">(.+?)<\/script>/s)[1])["@graph"];
 const entity=graph.find(item=>item["@type"]==="Person");
 assert.equal(entity.name,d.name);
 assert.equal(entity.jobTitle,d.specialty);
 assert(entity.sameAs.includes(d.externalProfile));
 assert.equal(entity.url,origin+path);
 if(city==="islamabad"){
  assert.equal(d.consultationMode,"video-only");
  assert(!entity.workLocation && !d.hospital && html.includes("Video consultations only"));
 }else related.push(city);
 for(const route of ["doctors",...related]){
  assert(text(route+"/index.html").includes('href="'+path+'"'),"Missing profile in "+route+" for "+slug);
 }
 assert(pages.has(origin+path));
 assert(html.includes('lang="ur" dir="rtl"'));
}
const karachiProfile="/doctors/karachi/dr-muhammad-ali/";
const karachiSpecialty="/doctors/karachi/pulmonologists/";
const aliHtml=text(karachiProfile.slice(1)+"index.html");
assert(aliHtml.includes('src="/assets/dr-muhammad-ali-karachi.jpg"'));
assert(readFileSync("assets/dr-muhammad-ali-karachi.jpg").length>0);
const aliGraph=JSON.parse(aliHtml.match(/<script type="application\/ld\+json">(.+?)<\/script>/s)[1])["@graph"];
const aliFaq=aliGraph.find(n=>n["@type"]==="FAQPage").mainEntity;
assert.equal(aliFaq.length,12);
for(const q of aliFaq){
 assert(aliHtml.includes('id="'+new URL(q.url).hash.slice(1)+'"'));
 for(const value of [q.name,q.acceptedAnswer.text])assert(aliHtml.split("</head>")[1].includes(value));
}
const karachi=text("karachi/index.html");
const list=JSON.parse(karachi.match(/<script type="application\/ld\+json">(.+?)<\/script>/s)[1])["@graph"].find(n=>n["@type"]==="ItemList");
const localDoctors=db.doctors.filter(d=>d.city==="Karachi");
assert.equal(list.numberOfItems,localDoctors.length);
assert.deepEqual(list.itemListElement.map(x=>x.item.url).sort(),localDoctors.map(d=>origin+d.url).sort());
assert(text("index.html").includes('href="'+karachiProfile+'"'));
assert(text("hospitals/index.html").includes('href="'+karachiProfile+'#clinics"'));
assert(pages.has(origin+karachiSpecialty));
for(const page of ["karachi","specialties","doctors/karachi/dr-muhammad-ali"]){
 assert(text(page+"/index.html").includes('href="'+karachiSpecialty+'"'));
}
const profilePath="/doctors/khairpur/dr-bakhtawar-bilal-soomro/";
const watchPath="/videos/dr-bakhtawar-bilal-soomro/";
const profile=text(profilePath.slice(1)+"index.html");
const watch=text(watchPath.slice(1)+"index.html");
const graph=JSON.parse(profile.match(/<script type="application\/ld\+json">(.+?)<\/script>/s)[1])["@graph"];
const faq=graph.find(n=>n["@type"]==="FAQPage").mainEntity;
assert.equal(faq.length,16);
for(const item of faq){
 const slug=new URL(item.url).hash.slice(1);
 assert(profile.includes('id="'+slug+'"'));
 for(const value of [item.name,item.acceptedAnswer.text])assert(profile.includes(value));
}
assert(profile.includes('href="'+watchPath+'"') && watch.includes('href="'+profilePath+'"'));
assert(watch.includes("youtube-nocookie.com/embed/oxCtfw3Aswc"));
assert(text("index.html").includes('href="'+profilePath+'"'));
for(const page of ["khairpur","doctors/khairpur"]){
 const html=text(page+"/index.html");
 const graph=JSON.parse(html.match(/<script type="application\/ld\+json">(.+?)<\/script>/s)[1])["@graph"];
 const list=graph.find(n=>n["@type"]==="ItemList");
 assert.equal(list.numberOfItems,list.itemListElement.length);
 assert.equal(list.numberOfItems,(html.match(/data-khp-card /g)||[]).length);
 assert.equal(list.itemListElement.filter(x=>x.item.url===origin+profilePath).length,1);
 assert.equal(list.itemListElement[0].item.url,origin+profilePath);
 assert.equal(html.match(/data-khp-card data-khp-name="([^"]+)"/)[1],"Dr. Bakhtawar Bilal Soomro");
 assert(html.includes('class="khp-card khp-card-featured"'));

}
for(const page of ["index.html","khairpur/index.html"]){
 const html=text(page);
 const spotlight=html.match(/<section class="doctor-spotlight".*?<\/section>/s)[0];
 for(const href of [profilePath,watchPath,"https://slashcure.com/consultant-physicians/khairpur/dr-bakhtawar-bilal-soomro"]){
  assert(spotlight.includes('href="'+href+'"'),page+" featured link "+href);
 }
 assert(spotlight.includes('src="/assets/dr-bakhtawar-bilal-soomro.jpg"'));
 assert(html.includes('href="#featured-doctor-name"'));
}
console.log("PASS:",Object.keys(routes).length,"profiles, clinic and video labels, city and specialty links, unique destinations and canonical discovery files");
