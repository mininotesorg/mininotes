package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.mininotes.desktop.platform.content.Context;

/**
 * The pictures one picture is browsed among, in the real notebook (decision 373): those of the place it is shown in, a
 * folder, Temp or Home, never those of another. Made-up files.
 */
public class PicturesShownStoreTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private NoteStore store;
    @Before public void open() throws Exception {store=new NoteStore(new Context(temp.newFolder("pad")));store.getWritableDatabase();}
    @After public void close(){store.close();}

    @Test public void aPictureIsBrowsedAmongThoseOfWhereItIsShown() throws Exception {
        long now=System.currentTimeMillis();
        String kitchen=store.addCollectionIn(Things.HOME,"Kitchen").id;
        NoteStore.Held inFolder=file(kitchen,"soup.png","image/png"),onHome=file(Things.HOME,"door.jpg","image/jpeg"),
            list=file(Things.HOME,"list.txt","text/plain"),tempA=file(Things.HOME,"a.png","image/png"),tempB=file(Things.HOME,"b.png","image/png");
        store.makeTemporary(NoteStore.Branch.Kind.FILE,tempA.id,now+86_400_000L);
        store.makeTemporary(NoteStore.Branch.Kind.FILE,tempB.id,now+2*86_400_000L);
        assertEquals(kitchen,store.shownWhere(inFolder));
        assertEquals(Things.HOME,store.shownWhere(onHome));
        assertEquals(NoteStore.TEMP,store.shownWhere(store.file(tempA.id)));
        assertEquals(List.of("soup.png"),names(store.picturesShownIn(kitchen,now)));
        // Temp's two, and nothing that is not a picture or not in Temp.
        List<String> inTemp=names(store.picturesShownIn(NoteStore.TEMP,now));
        assertEquals(2,inTemp.size());assertTrue(inTemp.contains("a.png"));assertTrue(inTemp.contains("b.png"));
        // Home's own picture; the text file is not one.
        List<String> home=names(store.picturesShownIn(Things.HOME,now));
        assertTrue(home.contains("door.jpg"));assertFalse(home.contains("list.txt"));assertFalse(home.contains("soup.png"));
    }

    private NoteStore.Held file(String in,String name,String kind) throws Exception {
        NoteStore.Held one=store.opening(NoteStore.Branch.Kind.COLLECTION,in,name,kind,8);
        Files.write(store.fileFor(one.id).toPath(),"made up!".getBytes(StandardCharsets.UTF_8));store.keep(one);return one;
    }
    private static List<String> names(List<NoteStore.Held> files){List<String> out=new java.util.ArrayList<>();for(NoteStore.Held one:files)out.add(one.name);return out;}
}
