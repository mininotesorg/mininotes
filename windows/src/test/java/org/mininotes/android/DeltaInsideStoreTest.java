package org.mininotes.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import com.eurobuddha.maxima.core.crypto.Hashes;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.mininotes.desktop.platform.content.Context;

/**
 * A change inside a line, between real notebooks (decision 356; the owner, 2026-11-17). Two synthetic devices of the owner's,
 * no node and no network, as in DeltaStoreTest: a word typed into a long paragraph goes as a few hundred bytes to a build that
 * has said it reads a change inside a line, and arrives as the very text; to one that has said only that it reads changes, the
 * changed paragraph goes again whole, as before; a build that knows only changes of
 * whole lines and is sent the new form anyway takes nothing and answers nothing, so the whole note is asked for; and the
 * capability is kept per device as the one for changes is.
 */
public class DeltaInsideStoreTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private final List<NoteStore> open=new ArrayList<>();
    @After public void close(){for(NoteStore one:open)one.close();}

    private static final String PC="MxInsidePcFixture@127.0.0.1:9811",PHONE="MxInsidePhoneFixture@127.0.0.1:9812";

    private final class Device {
        final Context context;final NoteStore store;final Keys keys;final String at,name;
        Device(String name,String at) throws Exception {
            this.at=at;this.name=name;
            context=new Context(temp.newFolder(name));store=new NoteStore(context);store.getWritableDatabase();open.add(store);
            keys=new Keys(context);store.mySigningKey=Base64.getEncoder().encodeToString(keys.signing().getPublic().getEncoded());
            store.myName=name;store.myAddress=at;
        }
        void pair(Device other) throws Exception {
            store.pairedWith(other.at,other.name,true,other.keys.agreement().getPublic().getEncoded(),other.keys.signing().getPublic().getEncoded());
        }
        void write(String id,String body){NoteStore.Note n=store.get(id);n.body=body;n.revision++;store.save(n);}
    }

    private static byte[] page(String id){UUID u=UUID.fromString(id);return java.nio.ByteBuffer.allocate(16).putLong(u.getMostSignificantBits()).putLong(u.getLeastSignificantBits()).array();}

    private Device pc,phone;
    private String id;

    /** What one sending was: whether it went as a change, as a change inside a line, and how many bytes. */
    private static final class Went {
        final boolean change,inside;final int bytes;
        Went(boolean change,boolean inside,int bytes){this.change=change;this.inside=inside;this.bytes=bytes;}
    }

    /**
     * One note from one device to another, as Post sends it; heard there, answered where written down, as DeltaStoreTest does.
     * {@code oldReader}: the mark of a change inside a line is changed on the way to one this build does not know, which is how a
     * build that knows only changes of whole lines meets it.
     */
    private Went send(Device from,Device to,String id,boolean reads,boolean inside,boolean oldReader) throws Exception {
        NoteStore.Note n=from.store.get(id);
        Parcel.Sent going=Post.parcelFor(from.store,from.store.address(to.at),n,from.store.above(id),true,true);
        Parcel.Sent change=Post.changeFor(from.store,to.at,n,going,reads,inside,false);
        byte[] text=Parcel.wrap(change!=null?change:going,Envelope.MAX_TEXT);
        boolean pieces=change!=null&&change.change.mark()==Delta.INSIDE_MARK;
        if(oldReader&&pieces) {
            int mark=indexOf(text,"MND2".getBytes(StandardCharsets.US_ASCII));
            assertTrue(mark>0);
            System.arraycopy("MNZ9".getBytes(StandardCharsets.US_ASCII),0,text,mark,4);
        }
        byte[] sealed=Envelope.seal(page(id),n.revision,System.currentTimeMillis(),text,from.keys.signing(),to.keys.agreement().getPublic());
        from.store.handedOver(to.at,id,n.revision);
        Post.arrived(null,to.store,to.keys,sealed);
        NoteStore.Note there=to.store.get(id);
        boolean took=there!=null&&there.revision==n.revision&&there.body.equals(n.body);
        if(there!=null&&to.store.versions(id).stream().anyMatch(v->v.revision==n.revision&&v.body.equals(n.body)))
            from.store.acknowledged(to.at,id,n.revision,took);
        from.store.keepVersion(id,n.revision,"",n.title,n.body);
        return new Went(change!=null,pieces,text.length);
    }

    private static int indexOf(byte[] in,byte[] what) {
        outer: for(int at=0;at+what.length<=in.length;at++) {
            for(int one=0;one<what.length;one++)if(in[at+one]!=what[one])continue outer;
            return at;
        }
        return -1;
    }

    /** One paragraph, no line break, about {@code characters} long. */
    private static String paragraph(int characters,String about) {
        StringBuilder out=new StringBuilder();
        for(int sentence=1;out.length()<characters;sentence++)
            out.append("Sentence ").append(sentence).append(" is about ").append(about).append(". ");
        return out.toString();
    }

    @Before public void two() throws Exception {
        Hashes.setSha3(Sha3::of);
        pc=new Device("PC",PC);phone=new Device("Phone",PHONE);
        pc.pair(phone);phone.pair(pc);
        pc.store.addShare(new Sharing.Rule(Sharing.Scope.LIBRARY,Sharing.EVERYTHING,PHONE,true));
        phone.store.addShare(new Sharing.Rule(Sharing.Scope.LIBRARY,Sharing.EVERYTHING,PC,true));
        NoteStore.Note n=new NoteStore.Note();n.book=phone.store.someBook();n.title="Paragraphs";
        n.body=paragraph(6000,"the garden")+"\n\n"+paragraph(6000,"the letters")+"\n\n"+paragraph(6000,"the shopping");
        n.revision=1;phone.store.save(n);id=n.id;
    }

    @Test public void aWordTypedIntoAParagraphGoesAsAFewHundredBytesAndArrivesExact() throws Exception {
        assertFalse("nothing agreed yet: whole",send(phone,pc,id,true,true,false).change);
        String now=phone.store.get(id).body.replace("Sentence 30 is about the letters","Sentence 30 is about the long letters");
        phone.write(id,now);
        Went went=send(phone,pc,id,true,true,false);
        assertTrue("a change",went.change);
        assertTrue("inside the line",went.inside);
        assertTrue("a change of "+went.bytes+" bytes",went.bytes<1000);
        assertEquals("the very text",now,pc.store.get(id).body);
        assertEquals(2,phone.store.agreedAt(id,PC));

        // And a line break typed into the middle of another, then emoji: each the very text.
        String next=now.replace("Sentence 12 is about the shopping. ","Sentence 12 is about the shopping.\n🌱 ");
        phone.write(id,next);
        Went again=send(phone,pc,id,true,true,false);
        assertTrue(again.inside);
        assertEquals(next,pc.store.get(id).body);
    }

    @Test public void toABuildThatReadsOnlyChangesOfLinesTheParagraphGoesWhole() throws Exception {
        send(phone,pc,id,true,false,false);
        String now=phone.store.get(id).body.replace("Sentence 30 is about the letters","Sentence 30 is about the long letters");
        phone.write(id,now);
        Went went=send(phone,pc,id,true,false,false);
        assertTrue("a change",went.change);
        assertFalse("of whole lines: the paragraph again",went.inside);
        assertTrue(went.bytes+" bytes",went.bytes>6000);
        assertEquals(now,pc.store.get(id).body);
    }

    @Test public void aBuildThatDoesNotKnowTheFormTakesNothingAndAnswersNothing() throws Exception {
        send(phone,pc,id,true,true,false);
        String before=pc.store.get(id).body;
        phone.write(id,phone.store.get(id).body.replace("Sentence 5 is about the garden","Sentence 5 is about the green garden"));
        Went went=send(phone,pc,id,true,true,true);
        assertTrue(went.inside);
        assertEquals("nothing taken",before,pc.store.get(id).body);
        assertEquals("nothing kept from it",0,pc.store.versions(id).stream().filter(v->v.revision==2).count());
        assertEquals("not answered, so still owed",1,phone.store.agreedAt(id,PC));
    }

    @Test public void theCapabilityIsKeptPerDeviceAsChangesAre() throws Exception {
        NoteStore.Contact them=phone.store.address(PC);
        String who=Post.fingerprint(them);
        assertFalse(who.isEmpty());
        assertFalse("nothing heard: never the new form",Post.readsChangesInside(phone.context,them));
        assertTrue("the first time",Post.changesInsideHeard(phone.context,who));
        assertFalse("heard again",Post.changesInsideHeard(phone.context,who));
        assertTrue(Post.readsChangesInside(phone.context,them));
        assertFalse("its own, not the one for changes",Post.readsChanges(phone.context,them));
        assertEquals(45,Receipt.CHANGES_INSIDE);
        assertEquals(Receipt.CHANGES_INSIDE,Receipt.open(Receipt.wrap(Receipt.CHANGES_INSIDE)));
    }
}
