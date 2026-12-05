package com.slashpromo.app;

import org.junit.Test;
import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

public class UpdateResumeTest {
    @Test public void interruptedApkResumesFromVerifiedRangeOrRestartsOnFullResponse()throws Exception{
        File file=File.createTempFile("apk-transfer",".part");
        try{
            byte[] content=new byte[180000];new java.util.Random(37).nextBytes(content);
            AtomicBoolean active=new AtomicBoolean(true);
            try{
                UpdateActivity.copyApk(new ByteArrayInputStream(content),file,false,content.length,active::get,
                        ignored->active.set(false));
                fail("Expected interruption");
            }catch(InterruptedIOException expected){}
            int at=(int)file.length();assertTrue(at>0&&at<content.length);
            assertFalse(UpdateActivity.validRange("bytes 0-179999/180000",at));
            assertFalse(UpdateActivity.validRange("bytes "+at+"-170000/180000",at));
            assertTrue(UpdateActivity.validRange("bytes "+at+"-179999/180000",at));
            UpdateActivity.copyApk(new ByteArrayInputStream(content,at,content.length-at),file,true,content.length-at,()->true,null);
            assertArrayEquals(content,Files.readAllBytes(file.toPath()));
            byte[] replacement=Arrays.copyOf(content,9123);
            UpdateActivity.copyApk(new ByteArrayInputStream(replacement),file,false,replacement.length,()->true,null);
            assertArrayEquals(replacement,Files.readAllBytes(file.toPath()));
        }finally{file.delete();}
    }
}
