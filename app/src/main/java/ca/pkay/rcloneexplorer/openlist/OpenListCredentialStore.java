package ca.pkay.rcloneexplorer.openlist;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** One OpenList login, on this device only. The server password hash is a
 * reusable credential: protect it exactly like a password. Never back it up. */
final class OpenListCredentialStore {
    private static final String ALIAS="roundlist.openlist.login.v1";
    private static final Object LOCK=new Object();
    private static final byte[] AAD="RoundList OpenList credential v1".getBytes(StandardCharsets.UTF_8);
    private final AtomicFile file;
    static final class Login {
        final String address, username, hash;
        Login(String address,String username,String hash){this.address=address;this.username=username;this.hash=hash;}
        boolean matches(String address,String username){return this.address.equals(address)&&this.username.equals(username);}
    }
    OpenListCredentialStore(Context context){
        file=new AtomicFile(new File(context.getNoBackupFilesDir(),"openlist-login.v1"));
    }
    private KeyStore keyStore()throws Exception{
        KeyStore keys=KeyStore.getInstance("AndroidKeyStore");keys.load(null);return keys;
    }
    private SecretKey key(boolean create)throws Exception{
        KeyStore keys=keyStore();
        if(keys.containsAlias(ALIAS))return (SecretKey)keys.getKey(ALIAS,null);
        if(!create)throw new IOException("登录密钥不存在");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
    Login read(){
        synchronized(LOCK){
            byte[] plain=null;
            try{
                byte[] bytes=file.readFully();
                if(bytes.length<29||bytes.length>65536||bytes[0]!=1)throw new IOException("Invalid saved login");
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,bytes,1,12));
                cipher.updateAAD(AAD);plain=cipher.doFinal(bytes,13,bytes.length-13);
                JSONObject json=new JSONObject(new String(plain,StandardCharsets.UTF_8));
                Login login=new Login(json.getString("address"),json.getString("username"),json.getString("hash"));
                if(!new OpenListClient(login.address).secure()||login.username.isEmpty()||!login.hash.matches("[0-9a-f]{64}"))throw new IOException("Invalid saved login");
                return login;
            }catch(FileNotFoundException e){return null;}
            catch(Exception e){forget();return null;}
            finally{if(plain!=null)Arrays.fill(plain,(byte)0);}
        }
    }
    void save(Login login)throws Exception{
        if(!new OpenListClient(login.address).secure()||login.username.isEmpty()||!login.hash.matches("[0-9a-f]{64}"))throw new IOException("Invalid saved login");
        synchronized(LOCK){
            byte[] plain=null;FileOutputStream out=null;
            try{
                plain=new JSONObject().put("address",login.address).put("username",login.username).put("hash",login.hash).toString().getBytes(StandardCharsets.UTF_8);
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(true));cipher.updateAAD(AAD);
                byte[] iv=cipher.getIV();if(iv.length!=12)throw new IOException("Invalid IV");
                byte[] encrypted=cipher.doFinal(plain);
                out=file.startWrite();out.write(1);out.write(iv);out.write(encrypted);file.finishWrite(out);out=null;
            }finally{if(out!=null)file.failWrite(out);if(plain!=null)Arrays.fill(plain,(byte)0);}
        }
    }
    void forget(){
        synchronized(LOCK){file.delete();try{keyStore().deleteEntry(ALIAS);}catch(Exception ignored){}}
    }
}
