import ca.pkay.rcloneexplorer.openlist.OpenListClient;
import com.sun.net.httpserver.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public class OpenListClientTest {
  static void check(boolean b,String name){if(!b)throw new AssertionError(name);}
  public static void main(String[] args)throws Exception{
    HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    AtomicInteger uploads=new AtomicInteger(),shares=new AtomicInteger();
    server.createContext("/list/api/", x->{
      try{
        String path=x.getRequestURI().getPath();
        byte[] body=x.getRequestBody().readAllBytes();
        String text=new String(body,StandardCharsets.UTF_8);
        Object data=JSONObject.NULL;int code=200;String msg="success";
        if(path.endsWith("/auth/login/hash")){
          JSONObject req=new JSONObject(text);
          check(req.getString("password").equals(OpenListClient.passwordHash("test-password")),"hashed password");
          check(req.getString("otp_code").equals("123456"),"OTP");
          check(x.getRequestHeaders().getFirst("Authorization")==null,"login not authenticated");
          data=new JSONObject().put("token","test-token");
        } else {
          check("test-token".equals(x.getRequestHeaders().getFirst("Authorization")),"token header");
          if(path.endsWith("/me"))data=new JSONObject().put("username","test").put("role",0).put("base_path","/restricted");
          else if(path.endsWith("/fs/list")){
            JSONObject req=new JSONObject(text);check("/".equals(req.getString("path")),"relative list path");
            data=new JSONObject().put("content",new JSONArray().put(new JSONObject().put("name","中文 文件.txt").put("is_dir",false)));
          }else if(path.endsWith("/fs/put")){
            check("PUT".equals(x.getRequestMethod()),"PUT stream");
            check("/中文 文件.txt".equals(URLDecoder.decode(x.getRequestHeaders().getFirst("File-Path"),"UTF-8")),"percent encoded file path");
            check("false".equals(x.getRequestHeaders().getFirst("Overwrite")),"no overwrite");
            check(Arrays.equals(body,new byte[]{1,2,3,4}),"stream exact content");
            if(uploads.incrementAndGet()>1){code=403;msg="file exists";}
          }else if(path.endsWith("/share/create")){
            JSONObject req=new JSONObject(text);
            check(req.getJSONArray("files").getString(0).equals("/restricted/中文 文件.txt"),"absolute share path");
            check(req.getString("pwd").equals("testpass"),"share password");
            check(req.getInt("max_accessed")==4,"access count");
            check(req.getString("expires").endsWith("Z"),"UTC expiry");
            shares.incrementAndGet();data=new JSONObject().put("id","abc123");
          }else if(path.endsWith("/fs/mkdir")){
            check(new JSONObject(text).getString("path").equals("/folder"),"mkdir");
          }else throw new AssertionError(path);
        }
        byte[] response=new JSONObject().put("code",code).put("message",msg).put("data",data).toString().getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(200,response.length);try(OutputStream out=x.getResponseBody()){out.write(response);}
      }catch(Throwable e){e.printStackTrace();try{x.sendResponseHeaders(500,-1);}finally{x.close();}}
    });
    server.start();
    try{
      String base="http://127.0.0.1:"+server.getAddress().getPort()+"/list";
      OpenListClient c=new OpenListClient(base+"/");
      check(c.address().equals(base),"deployment under subpath");
      check(c.login("test","test-password","123456").equals("test"),"login and current user");
      c.logout();
      java.lang.reflect.Method hashLogin=OpenListClient.class.getDeclaredMethod("loginHash",String.class,String.class,String.class);
      hashLogin.setAccessible(true);
      check("test".equals(hashLogin.invoke(c,"test",OpenListClient.passwordHash("test-password"),"123456")),"remembered hash logs in without double hashing");
      try{hashLogin.invoke(c,"test","test-password","");throw new AssertionError("must reject plaintext as hash");}
      catch(java.lang.reflect.InvocationTargetException e){check(e.getCause() instanceof IOException,"invalid hash rejected");}
      check(c.list("/",1,100,false).getJSONObject(0).getString("name").equals("中文 文件.txt"),"listing");
      String remote=OpenListClient.child("/","中文 文件.txt");
      c.mkdir("/folder");
      c.upload(remote,new ByteArrayInputStream(new byte[]{1,2,3,4}),4,(done,total)->check(done<=total,"upload progress"));
      try{c.upload(remote,new ByteArrayInputStream(new byte[]{1,2,3,4}),4,null);throw new AssertionError("must not overwrite");}catch(IOException e){check(e.getMessage().equals("目标文件已存在"),"collision localized");}
      check(c.createShare(List.of(remote),"testpass",7,4).equals(base+"/@s/abc123"),"share URL no auth token");
      check(shares.get()==1,"one share created");
      try{OpenListClient.child("/","../oops");throw new AssertionError("unsafe path");}catch(IOException expected){}
      java.lang.reflect.Method copyMethod=OpenListClient.class.getDeclaredMethod("sessionCopy");
      copyMethod.setAccessible(true);
      OpenListClient copy=(OpenListClient)copyMethod.invoke(c);
      check(copy!=c&&copy.address().equals(base)&&copy.loggedIn(),"independent memory-only session");
      copy.cancel();check(copy.list("/",1,100,false).length()==1,"copy cancel/request independence");
      c.logout();check(!c.loggedIn(),"logout clears token");
      check(copy.loggedIn(),"activity snapshot has independent request state");
      copy.logout();check(!copy.loggedIn(),"copy logout clears token");
      try{OpenListClient.child("/","..\\secret");throw new AssertionError("unsafe alternate separator");}catch(IOException expected){}
      System.out.println("PASS: login, list, mkdir, UTF-8 streaming upload with no overwrite, scoped sharing, expiry, password, access limits, share URL, logout");
    }finally{server.stop(0);}
  }
}
