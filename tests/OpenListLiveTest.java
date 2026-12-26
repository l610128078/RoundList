import ca.pkay.rcloneexplorer.openlist.OpenListClient;
import java.io.*;
import java.util.*;
import org.json.*;
public class OpenListLiveTest {
 public static void main(String[] args)throws Exception{
  OpenListClient c=new OpenListClient(args[0]);
  c.login("admin",args[1],"");
  String name="RoundList 测试 "+System.currentTimeMillis()+".txt";
  String path=OpenListClient.child("/test",name);
  byte[] bytes="OpenList API live smoke test".getBytes(java.nio.charset.StandardCharsets.UTF_8);
  c.upload(path,new ByteArrayInputStream(bytes),bytes.length,null);
  JSONArray result=c.list("/test",1,100,true);
  boolean found=false;for(int i=0;i<result.length();i++)if(result.getJSONObject(i).getString("name").equals(name))found=true;
  if(!found)throw new AssertionError("uploaded file not listed");
  String link=c.createShare(List.of(path),"samplecode",1,5);
  if(!link.startsWith(args[0]+"/@s/"))throw new AssertionError("invalid share URL");
  System.out.println("PASS: Actual OpenList v4 login, upload, list and share creation.");
  System.out.println(link);
 }
}
