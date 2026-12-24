package com.slashpromo.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Read-only local lookup. Optional missing-term reporting is handled separately. */
final class MedicalDictionary {
    static final String EDITION = "android-158";
    static final String INTERNAL_EDITION = "3f1f5c59c5e3134027c83fa4d561d5ffbc57b0a6";
    static final String INTERNAL = "internal";
    static final String BASE = "https://raw.githubusercontent.com/hospitalpro26/slashpromo-site/";
    static final int PAGE = 30;
    static final class Pack {
        final String key, title, file, digest, first, last, compressed, revision;
        final JSONObject remote;
        final boolean common;
        final SortedMap<String,Integer> specialties=new TreeMap<>();
        final int count, bytes, size;
        final File target;
        final Pack previous;

        Pack(JSONObject meta, File dir) throws Exception {
            this(meta,dir,null);
        }
        Pack(JSONObject meta, File dir, Pack fallback) throws Exception {
            remote=fallback==null?null:meta;
            revision=remote==null?"":remote.getString("revision");
            if(remote!=null && !revision.matches("android-[1-9][0-9]{0,8}|[0-9a-f]{40}|main"))
                throw new IOException("Invalid dictionary revision");
            key = meta.getString("key");
            title = meta.getString("title");
            first = meta.optString("start","");
            last = meta.optString("end","");
            common = meta.optBoolean("common");
            file = meta.getString("file");
            digest = meta.getString("sha256");
            compressed = meta.optString("compressed","");
            bytes = meta.getInt("bytes");
            size = meta.getInt("size");
            count = meta.getInt("count");
            if (!key.matches("[a-z]+") || !file.matches(key+"-[0-9a-f]{12}\\.db\\.gz")
                    || !digest.matches("[0-9a-f]{64}") || count<=0 || bytes<=0 || size<=0)
                throw new IOException("Invalid dictionary metadata");
            if (internal()) {
                JSONObject groups=meta.getJSONObject("specialties");
                long n=0;
                for(Iterator<String> it=groups.keys();it.hasNext();) {
                    String name=it.next();
                    int value=groups.getInt(name);
                    if(name.isEmpty() || name.length()>160 || value<0)throw new IOException("Invalid specialty");
                    specialties.put(name,value);
                    n+=value;
                }
                if(n!=count)throw new IOException("Invalid specialty counts");
            }
            target = new File(dir,file.substring(0,file.length()-3));
            // A previous edition stays readable until the entire new database verifies.
            previous = fallback!=null ? fallback : internal() && meta.has("previous") ? new Pack(meta.getJSONObject("previous"),dir) : null;
        }

        boolean internal(){return INTERNAL.equals(key);}
        String url(boolean english){
            if(remote!=null)return BASE+revision+(english?"/android/lexicon/":"/android/dictionary/")+file;
            if(english)return BASE+"android-161/android/lexicon/"+file;
            return BASE+(internal()?INTERNAL_EDITION:EDITION)+"/android/dictionary/"+file;
        }
        boolean upgradeAvailable() { return !installed() && previous!=null && previous.available(); }
        boolean available() { return installed() || upgradeAvailable(); }
        Pack readable() { return upgradeAvailable() ? previous.readable() : this; }
        boolean removeFiles() {
            if(previous!=null && !previous.removeFiles())return false;
            if(remote!=null){
                File pointer=DictionaryRefresh.pointer(this);
                if(pointer.exists() && !pointer.delete())return false;
            }
            return !target.exists() || target.delete();
        }
        boolean installed() { return target.isFile() && target.length()==size; }
        SQLiteDatabase open(File db) {
            return SQLiteDatabase.openDatabase(db.getPath(),null,
                    SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        }
    }

    static List<Pack> catalog(Context context) { return catalog(context,false); }

    static List<Pack> catalog(Context context,boolean english) {
        try (InputStream in=context.getResources().openRawResource(english?R.raw.english_dictionary:R.raw.medical_dictionary);
             ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buf=new byte[4096];
            for(int n;(n=in.read(buf))!=-1;) out.write(buf,0,n);
            JSONArray items=new JSONArray(out.toString("UTF-8"));
            ArrayList<Pack> packs=new ArrayList<>();
            File dir=new File(context.getNoBackupFilesDir(),english?"english-dictionary":"medical-dictionary");
            for(int i=0;i<items.length();i++) packs.add(DictionaryRefresh.current(new Pack(items.getJSONObject(i),dir),english));
            return packs;
        } catch (Exception e) { throw new IllegalStateException("Missing dictionary catalog",e); }
    }

    interface Transfer {
        boolean active();
        void update(DownloadProgress progress);
    }

    static void download(Context c, String selection, Transfer job) throws Exception {
        download(c,selection,job,false);
    }

    static String download(Context c,String selection,Transfer job,boolean english) throws Exception {
        return DictionaryRefresh.download(catalog(c,english),selection,job,english);
    }

    static String hex(MessageDigest digest) {
        StringBuilder hex=new StringBuilder();
        for(byte b:digest.digest())hex.append(String.format(Locale.US,"%02x",b&255));
        return hex.toString();
    }

    // Validate both the bounded archive and the decoded data before opening it read-only.
    // A failed download must never replace a working copy.
    static void install(Pack pack, InputStream stream, long start, long total, Transfer job) throws Exception {
        File dir=pack.target.getParentFile();
        if(!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())throw new IOException("Storage unavailable");
        if(dir.getUsableSpace()<pack.size+1048576L)throw new IOException("Insufficient space");
        File tmp=File.createTempFile("pending-", ".part",dir);
        try {
            MessageDigest sha=MessageDigest.getInstance("SHA-256");
            MessageDigest archive=MessageDigest.getInstance("SHA-256");
            final long[] received={0};
            InputStream counted=new FilterInputStream(stream) {
                long sent=-1;
                void track(int n) throws IOException {
                    if(n<0)return;
                    long read=received[0]+=n;
                    if(read>pack.bytes || !job.active())throw new InterruptedIOException();
                    long percentage=100L*(start+read)/total;
                    if(percentage!=sent) {
                        sent=percentage;
                        job.update(new DownloadProgress(DownloadProgress.Stage.DOWNLOADING,start+read,total,pack.title));
                    }
                }
                @Override public int read() throws IOException {
                    int value=in.read(); track(value<0?-1:1); if(value>=0)archive.update((byte)value); return value;
                }
                @Override public int read(byte[] b,int off,int len) throws IOException {
                    int n=in.read(b,off,len); track(n); if(n>0)archive.update(b,off,n); return n;
                }
            };
            try(GZIPInputStream in=new GZIPInputStream(new BufferedInputStream(counted,32768),32768);
                FileOutputStream out=new FileOutputStream(tmp)) {
                byte[] buffer=new byte[65536];
                int written=0;
                for(int n;(n=in.read(buffer))!=-1;) {
                    written+=n;
                    if(written>pack.size || !job.active())throw new InterruptedIOException();
                    sha.update(buffer,0,n);
                    out.write(buffer,0,n);
                }
                out.getFD().sync();
            }
            job.update(new DownloadProgress(DownloadProgress.Stage.VERIFYING,start+pack.bytes,total,
                    "Verifying "+pack.title+"…"));
            if(received[0]!=pack.bytes || tmp.length()!=pack.size || !pack.digest.equals(hex(sha))
                    || (!pack.compressed.isEmpty() && !pack.compressed.equals(hex(archive))))
                throw new IOException("Incomplete database");
            try(SQLiteDatabase db=pack.open(tmp);
                Cursor row=db.rawQuery("SELECT (SELECT count(*) FROM entries), (SELECT count(*) FROM lookup)",null)) {
                if(db.getVersion()!=1 || !row.moveToFirst() || row.getInt(0)!=pack.count || row.getInt(1)!=pack.count)
                    throw new IOException("Missing entries");
                if(pack.remote!=null)DictionaryRefresh.validateSchema(db,pack);
            }
            if(!job.active())throw new InterruptedIOException();
            if(!tmp.renameTo(pack.target))throw new IOException("Install failed");
        } finally { if(tmp.exists())tmp.delete(); }
    }

    // Kept in sync with scripts/medical_reference.py
    static String normalize(String input) {
        return Normalizer.normalize(input.toLowerCase(Locale.ROOT),Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+","").replace("haem","hem").replace("aemia","emia")
                .replace("oed","ed").replace("oesoph","esoph").replace("paed","ped")
                .replace("gynae","gyne").replace("ischaem","ischem").replace("diarrhoea","diarrhea")
                .replace("melaena","melena").replace("gynaeco","gyneco").replace("pnoea","pnea")
                .replace("coeliac","celiac").replace("tumour","tumor").replace("leuka","leuk")
                .replace("anaesth","anesth").replace("orthopaed","orthoped").replace("oestrog","estrog")
                .replace("'","").replace("’","").replaceAll("[^a-z0-9]+"," ").trim();
    }

    static final class Hit {
        final Pack pack;
        final String id, title, term, specialty;
        final int rank;
        Hit(Pack p, Cursor row) {
            pack=p; id=row.getString(0); title=row.getString(1);
            term=row.getString(2); rank=row.getInt(3);
            specialty=row.getColumnCount()>4?row.getString(4):"";
        }
    }
    static final class Definition {
        final Hit hit;
        final String aliases, notes, source, guide, credit;
        final List<Hit> related;
        Definition(Hit item,Cursor c,List<Hit> other) {
            hit=item; aliases=c.getString(0); notes=c.getString(1); source=c.getString(2);
            guide=c.getString(3); credit=c.getString(4); related=other;
        }
    }

    // Access confined to a single query executor in the activity.
    static final class Index implements AutoCloseable {
        final List<Pack> packs;
        final Map<String,SQLiteDatabase> open=new HashMap<>();
        Index(List<Pack> packs) { this.packs=packs; }
        SQLiteDatabase db(Pack p) {
            SQLiteDatabase db=open.get(p.key);
            File file=p.readable().target;
            if(db==null || !file.getPath().equals(db.getPath())) {
                if(db!=null)db.close();
                open.remove(p.key);
                db=p.open(file);
                open.put(p.key,db);
            }
            return db;
        }
        public void close() {
            for(SQLiteDatabase db:open.values()) db.close();
            open.clear();
        }

        List<Hit> search(String input,String filter,String letter,int limit) {
            return search(input,filter,letter,limit,"");
        }

        List<Hit> search(String input,String filter,String letter,int limit,String specialty) {
            String q=normalize(input);
            List<Hit> hits=new ArrayList<>();
            if(!input.trim().isEmpty() && q.isEmpty()) return hits;
            for(Pack p:packs) {
                if(!p.available() || !filter.isEmpty() && !filter.equals(p.key))continue;
                String extra=p.internal()?",specialty":"";
                String sql;
                ArrayList<String> args=new ArrayList<>();
                if(!q.isEmpty()) {
                    sql="SELECT id,title,term,CASE WHEN term=? THEN 0 WHEN instr(names,?)>0 THEN 1 "+
                        "WHEN instr(term,?)=1 THEN 2 WHEN instr(names,?)>0 THEN 3 "+
                        "WHEN instr(term,?)>0 THEN 4 WHEN instr(names,?)>0 THEN 5 ELSE 6 END AS relevance"+
                        extra+" FROM lookup WHERE (instr(names,?)>0";
                    Collections.addAll(args,q,"|"+q+"|",q,"|"+q,q,q,q);
                    if(p.internal() && q.length()>=3) {
                        // "Chest pain" should also find "chest or back pain". Keep multiword
                        // matches in the clinical synopsis, with word boundaries and bound arguments.
                        String[] words=q.split(" ",8);
                        sql+=" OR ("+android.text.TextUtils.join(" AND ",
                                Collections.nCopies(words.length,"instr(presentation,?)>0"))+")";
                        for(int i=0;i<words.length;i++)
                            args.add(" "+words[i]+(i==words.length-1?"":" "));
                    }
                    sql+=")";
                } else {
                    String prefix=letter.toLowerCase(Locale.ROOT);
                    sql="SELECT id,title,term,0 AS relevance"+extra+" FROM lookup WHERE term>=? AND term<?";
                    Collections.addAll(args,prefix,prefix+"~");
                }
                if(p.internal() && INTERNAL.equals(filter) && !specialty.isEmpty()) {
                    sql+=" AND specialty=?";
                    args.add(specialty);
                }
                args.add(""+limit);
                try(Cursor rows=db(p).rawQuery(sql+" ORDER BY relevance,term LIMIT ?",args.toArray(new String[0]))) {
                    while(rows.moveToNext())hits.add(new Hit(p,rows));
                }
            }
            hits.sort(Comparator.comparingInt((Hit h)->h.rank)
                .thenComparing(h->h.rank<=1 && !q.isEmpty() && !h.pack.internal()).thenComparing(h->h.term));
            if(filter.isEmpty()){
                // Prefer the richer profile for a shared headword. Keep the original via category and saved ID.
                Set<String> profiles=new HashSet<>();
                for(Hit h:hits)if(h.pack.internal() && h.rank<6)profiles.add(h.term);
                hits.removeIf(h->!h.pack.internal() && profiles.contains(h.term));
            }
            return hits.size()>limit ? new ArrayList<>(hits.subList(0,limit)) : hits;
        }

        List<Hit> resolve(List<String> ids) {
            if(ids.isEmpty())return Collections.emptyList();
            Map<String,Hit> found=new HashMap<>();
            for(int first=0;first<ids.size();first+=200) {
                List<String> part=ids.subList(first,Math.min(first+200,ids.size()));
                String sql="SELECT id,title,'',0 FROM entries WHERE id IN ("+
                        android.text.TextUtils.join(",",Collections.nCopies(part.size(),"?"))+")";
                for(Pack p:packs) if(p.available()) {
                    String lookup=p.internal()?sql.replace("'',0 FROM entries","term,0,specialty FROM lookup"):sql;
                    try(Cursor c=db(p).rawQuery(lookup,part.toArray(new String[0]))) {
                        while(c.moveToNext())found.put(c.getString(0),new Hit(p,c));
                    }
                }
            }
            List<Hit> hits=new ArrayList<>();
            for(String id:ids)if(found.containsKey(id))hits.add(found.get(id));
            return hits;
        }
        Definition read(Hit item) {
            try(Cursor c=db(item.pack).rawQuery("SELECT aliases,notes,source,guide,credit,related FROM entries WHERE id=?",
                    new String[]{item.id})) {
                if(!c.moveToFirst()) throw new IllegalStateException("Missing dictionary entry");
                String ids=c.getString(5);
                List<Hit> related=new ArrayList<>();
                // Link shared headwords both ways, including old bookmarks and recent items.
                String term=normalize(item.title);
                for(Pack p:packs)if(p.available() && p.internal()!=item.pack.internal()){
                    try(Cursor other=db(p).rawQuery("SELECT id,title,term,0 FROM lookup WHERE term=? LIMIT 1",
                            new String[]{term})){
                        if(other.moveToFirst())related.add(new Hit(p,other));
                    }
                }
                if(!ids.isEmpty())related.addAll(resolve(Arrays.asList(ids.split(" "))));
                return new Definition(item,c,related);
            }
        }
    }
}
