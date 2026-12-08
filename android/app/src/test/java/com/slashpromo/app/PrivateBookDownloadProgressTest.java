package com.slashpromo.app;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.*;

public class PrivateBookDownloadProgressTest {
    @Test public void reportsActualBytesThenVerificationBeforeReturning() throws Exception {
        byte[] content=new byte[PrivateBookDownload.PIECE+4096];
        for(int i=0;i<content.length;i++)content[i]=(byte)(i%251);
        File expected=File.createTempFile("source-download", ".bin"), target=File.createTempFile("download-progress", ".part");
        try{
            Files.write(expected.toPath(),content);
            ArrayList<Long> progress=new ArrayList<>();ArrayList<String> events=new ArrayList<>();
            PrivateBookDownload.receive(target,content.length,OxfordTopicStudy.digest(expected),
                    (piece,length)->new ByteArrayInputStream(content,piece*PrivateBookDownload.PIECE,length),()->true,
                    new PrivateBookDownload.Progress(){
                        public void update(long bytes){progress.add(bytes);events.add("bytes");}
                        public void verifying(){events.add("verify");assertEquals(content.length,target.length());}
                    });
            assertEquals(Long.valueOf(0),progress.get(0));
            assertEquals(Long.valueOf(content.length),progress.get(progress.size()-1));
            assertEquals("verify",events.get(events.size()-1));
            assertTrue(progress.stream().anyMatch(n->n>0&&n<PrivateBookDownload.PIECE));
            assertArrayEquals(content,Files.readAllBytes(target.toPath()));
        }finally{expected.delete();target.delete();}
    }
    @Test public void interruptedPieceIsDiscardedAndRetryReportsRetainedBytes() throws Exception {
        byte[] content=new byte[PrivateBookDownload.PIECE+4096];
        File expected=File.createTempFile("source-download", ".bin"), target=File.createTempFile("download-progress", ".part");
        try{
            Files.write(expected.toPath(),content);String digest=OxfordTopicStudy.digest(expected);
            try{
                PrivateBookDownload.receive(target,content.length,digest,(piece,length)->{
                    if(piece==0)return new ByteArrayInputStream(content,0,length);
                    return new InputStream(){int read;public int read(){return read++<100?0:-1;}};
                },()->true,bytes->{});
                fail("An incomplete piece must not complete");
            }catch(IOException expectedFailure){}
            assertEquals(PrivateBookDownload.PIECE,target.length());
            ArrayList<Long> resumed=new ArrayList<>();
            PrivateBookDownload.receive(target,content.length,digest,
                    (piece,length)->{assertEquals(1,piece);return new ByteArrayInputStream(content,piece*PrivateBookDownload.PIECE,length);},
                    ()->true,resumed::add);
            assertEquals(Long.valueOf(PrivateBookDownload.PIECE),resumed.get(0));
            assertArrayEquals(content,Files.readAllBytes(target.toPath()));
        }finally{expected.delete();target.delete();}
    }
}
