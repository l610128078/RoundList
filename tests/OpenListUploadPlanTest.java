package ca.pkay.rcloneexplorer.openlist;
import com.sun.net.httpserver.HttpServer;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CancellationException;

public class OpenListUploadPlanTest {
  static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
  public static void main(String[] args)throws Exception{
    Set<String> files=new HashSet<>(Arrays.asList("/dir/base.apk","/dir/base (1).apk","/dir/replace.apk","/dir/skip.apk","/dir/cancel.apk"));
    List<String> attempts=new ArrayList<>(),shares=new ArrayList<>();
    HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/api/",x->{
      try{
        String route=x.getRequestURI().getPath();
        byte[] body=x.getRequestBody().readAllBytes();
        int code=200;String msg="success";Object data=JSONObject.NULL;
        if(route.endsWith("/auth/login/hash"))data=new JSONObject().put("token","mock");
        else if(route.endsWith("/me"))data=new JSONObject().put("username","mock").put("role",0).put("base_path","/restricted");
        else if(route.endsWith("/fs/put")){
          String remote=URLDecoder.decode(x.getRequestHeaders().getFirst("File-Path"),"UTF-8");
          String overwrite=x.getRequestHeaders().getFirst("Overwrite");
          attempts.add(remote+" "+overwrite);
          check(Arrays.equals(body,new byte[]{1,2,3}),"original content preserved");
          if(remote.equals("/dir/denied.apk")){code=403;msg="permission denied";}
          else if(files.contains(remote)&&!"true".equals(overwrite)){code=403;msg="file exists";}
          else files.add(remote);
        }else if(route.endsWith("/share/create")){
          JSONArray paths=new JSONObject(new String(body,StandardCharsets.UTF_8)).getJSONArray("files");
          for(int i=0;i<paths.length();i++)shares.add(paths.getString(i));
          data=new JSONObject().put("id","share");
        }else throw new AssertionError(route);
        byte[] response=new JSONObject().put("code",code).put("message",msg).put("data",data).toString().getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(200,response.length);try(OutputStream out=x.getResponseBody()){out.write(response);}
      }catch(Throwable e){e.printStackTrace();x.sendResponseHeaders(500,-1);x.close();}
    });
    server.start();
    try{
      OpenListClient c=new OpenListClient("http://127.0.0.1:"+server.getAddress().getPort());c.login("mock","pass","");
      OpenListUploadPlan.Upload send=(remote,overwrite)->c.upload(remote,new ByteArrayInputStream(new byte[]{1,2,3}),3,null,overwrite);
      String kept=OpenListUploadPlan.send("/dir","base.apk",send,remote->{check(remote.equals("/dir/base.apk"),"exact collision path");return OpenListUploadPlan.Choice.KEEP_BOTH;});
      check(kept.equals("/dir/base (2).apk"),"multiple collisions suffix");
      check(attempts.equals(Arrays.asList("/dir/base.apk false","/dir/base (1).apk false","/dir/base (2).apk false")),"no overwrite on keep both");
      String renamed=OpenListUploadPlan.send("/dir","手机应用.apk",send,r->{throw new AssertionError("unexpected collision");});
      check(renamed.equals("/dir/手机应用.apk"),"renamed destination");
      String skipped=OpenListUploadPlan.send("/dir","skip.apk",send,r->OpenListUploadPlan.Choice.SKIP);
      check(skipped==null&&attempts.get(attempts.size()-1).endsWith("false"),"skip no overwrite");
      try{OpenListUploadPlan.send("/dir","cancel.apk",send,r->OpenListUploadPlan.Choice.STOP);throw new AssertionError("cancel");}catch(CancellationException expected){}
      try{OpenListUploadPlan.send("/dir","denied.apk",send,r->{throw new AssertionError("permission is not a collision");});throw new AssertionError("denied");}catch(IOException e){check(e.getMessage().contains("permission denied"),"permission retained");}
      String replaced=OpenListUploadPlan.send("/dir","replace.apk",send,r->{check(r.equals("/dir/replace.apk"),"confirmed exact path");return OpenListUploadPlan.Choice.OVERWRITE;});
      check(attempts.get(attempts.size()-1).equals("/dir/replace.apk true"),"overwrite explicit");
      check(attempts.stream().filter(a->a.endsWith(" true")).count()==1,"only explicit overwrite");
      c.createShare(Arrays.asList(kept,renamed,replaced),"",7,0);
      check(shares.equals(Arrays.asList("/restricted/dir/base (2).apk","/restricted/dir/手机应用.apk","/restricted/dir/replace.apk")),"share actual final destinations");
      for(String bad:Arrays.asList("../base.apk","..","/base.apk","foo\\bar","\n","   ")){
        try{OpenListUploadPlan.checkedName(bad);throw new AssertionError("unsafe "+bad);}catch(IOException expected){}
      }
      check(!OpenListClient.isFileExists(403,"No permission")&&!OpenListClient.isFileExists(401,"file exists"),"strict mapping");
      System.out.println("PASS: APK collision, multiple unique retries, permission distinction, rename, skip, cancel, explicit overwrite, correct share paths, invalid names");
    }finally{server.stop(0);}
  }
}
