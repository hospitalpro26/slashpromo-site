package com.slashpromo.app;

import static org.junit.Assert.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import org.junit.Test;

public class BookRefreshTest {
    private JSONObject catalog() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get("../study/books-v1.json")), StandardCharsets.UTF_8));
    }
    @Test public void publishedRevisionsMatchAccountRoutesAndDrugReference() throws Exception {
        JSONObject source=catalog();
        for (PrivateBookDownload.Part part: PrivateBookDownload.Part.values()) {
            BookRefresh entry=new BookRefresh(source,part);
            assertEquals(part.hash,entry.sha);
            assertEquals(part.bytes,entry.size);
        }
        File data = new File("src/main/res/raw/drugs_dosages.json");
        assertTrue(new BookRefresh(source,null).current(data));
        assertTrue(BookRefresh.parse(Files.readAllBytes(data.toPath())).conditions.length()>0);
    }
    @Test public void rejectInvalidMetadataAndDifferentOriginalLayout() throws Exception {
        for(String key:new String[]{"size","sha","pdf","db"}) {
            JSONObject data=catalog();
            data.getJSONObject("CMDT").put(key,key.equals("size")?Long.MAX_VALUE:"a".repeat(64));
            if (key.equals("sha")) data.getJSONObject("CMDT").put(key,"bad");
            try { new BookRefresh(data,PrivateBookDownload.Part.CMDT); fail("Accepted "+key); }
            catch (IOException expected) { }
        }
    }
    @Test public void equalLengthCorruptionIsNotUpToDate() throws Exception {
        File file=File.createTempFile("saved-material",".bin");
        try {
            Files.write(file.toPath(),new byte[]{1,2});
            JSONObject data=catalog();
            data.getJSONObject("DRUGS").put("size",2).put("sha",OxfordTopicStudy.digest(file));
            BookRefresh remote=new BookRefresh(data,null);
            assertTrue(remote.current(file));
            Files.write(file.toPath(),new byte[]{2,1});
            assertFalse(remote.current(file));
        } finally {file.delete();}
    }
}
