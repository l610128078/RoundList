package ca.pkay.rcloneexplorer.openlist;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import android.util.AtomicFile;
import java.security.KeyStore;
import java.util.Arrays;
import static org.junit.Assert.*;

/** Android Keystore / no-backup storage tests, run on a fresh test install. */
public final class OpenListCredentialStoreTest {
    @Test public void encryptedAcrossInstancesBoundToAccountAndForgotten()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        OpenListCredentialStore store=new OpenListCredentialStore(c);
        store.forget();
        String hash=OpenListClient.passwordHash("fixture-only-password");
        OpenListCredentialStore.Login login=new OpenListCredentialStore.Login("https://openlist.example.invalid/sub","fixture-user",hash);
        File file=new File(c.getNoBackupFilesDir(),"openlist-login.v1");
        try{
            store.save(login);
            OpenListCredentialStore.Login read=new OpenListCredentialStore(c).read();
            assertNotNull(read);
            assertEquals(hash,read.hash);
            assertTrue(read.matches(login.address,login.username));
            assertFalse(read.matches("https://other.example.invalid",login.username));
            assertFalse(read.matches(login.address,"other-user"));
            byte[] first=new AtomicFile(file).readFully();
            String content=new String(first,StandardCharsets.UTF_8);
            assertFalse(content.contains(hash));assertFalse(content.contains(login.address));assertFalse(content.contains(login.username));
            store.save(login);
            byte[] second=new AtomicFile(file).readFully();
            assertFalse(Arrays.equals(first,second));
            second[second.length-1]^=1;try(FileOutputStream out=new FileOutputStream(file)){out.write(second);}
            assertNull(new OpenListCredentialStore(c).read());
            assertFalse(file.exists());
            store.save(login);store.forget();
            assertNull(new OpenListCredentialStore(c).read());
            assertFalse(file.exists());
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
            assertFalse(ks.containsAlias("roundlist.openlist.login.v1"));
        }finally{store.forget();}
    }
    @Test public void rejectsPlainHttp()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        OpenListCredentialStore store=new OpenListCredentialStore(c);store.forget();
        try{
            store.save(new OpenListCredentialStore.Login("http://openlist.example.invalid","fixture-user",OpenListClient.passwordHash("fixture")));
            fail("HTTP credential must not be saved");
        }catch(java.io.IOException expected){assertNull(store.read());}
        finally{store.forget();}
    }
}
