package ca.pkay.rcloneexplorer.openlist;

import org.json.JSONArray;
import org.json.JSONObject;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.*;

/** Native OpenList v4 client. Never sends tokens to redirects or includes them in share URLs. */
public final class OpenListClient {
    private final String base;
    private String token = "";
    private String home = "/";
    private volatile HttpURLConnection running;
    public interface Progress { void update(long sent, long total); }
    // Only a server's explicit file-exists response is a collision. In particular,
    // an arbitrary 403 is not an invitation to retry or overwrite.
    static final class FileExistsException extends IOException {
        FileExistsException(){super("目标文件已存在");}
    }
    static boolean isFileExists(int code,String message){
        String m=message.trim().toLowerCase(Locale.ROOT);
        return (code==403||code==409)&&(m.equals("file exists")||m.equals("file already exists"));
    }
    public OpenListClient(String address) throws Exception {
        URI u = new URI(address.trim());
        if (!("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme()))
                || u.getHost() == null || u.getUserInfo()!=null || u.getQuery()!=null || u.getFragment()!=null)
            throw new IOException("请输入完整的 HTTP/HTTPS OpenList 地址，不包含账号、查询参数或 #。");
        String normalized = u.toASCIIString();
        while (normalized.endsWith("/")) normalized=normalized.substring(0,normalized.length()-1);
        base=normalized;
    }
    public String address(){return base;}
    public boolean secure(){return base.toLowerCase(Locale.ROOT).startsWith("https://");}
    public static String child(String parent,String name) throws IOException {
        if (name==null || name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\") || name.indexOf(0)>=0)
            throw new IOException("无效的文件名");
        return (parent.equals("/") ? "" : parent)+"/"+name;
    }
    public static String parent(String path){int i=path.lastIndexOf('/');return i<=0?"/":path.substring(0,i);}
    private static String encodePath(String p) throws Exception {
        return URLEncoder.encode(p,"UTF-8").replace("+","%20").replace("%2F","/");
    }
    private HttpURLConnection open(String method,String route) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(base+route).openConnection();
        c.setConnectTimeout(15000);c.setReadTimeout(120000);c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);c.setRequestProperty("Accept","application/json");
        if(!token.isEmpty()) c.setRequestProperty("Authorization",token);
        running=c;return c;
    }
    public void cancel(){HttpURLConnection c=running;if(c!=null)c.disconnect();}
    private JSONObject response(HttpURLConnection c) throws Exception {
        int status=c.getResponseCode();
        if(status>=300 && status<400) throw new IOException("服务器重定向，请使用 OpenList 最终地址");
        InputStream s=status>=400?c.getErrorStream():c.getInputStream();
        if(s==null) throw new IOException("HTTP "+status);
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        try(InputStream in=s){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){b.write(buf,0,n);if(b.size()>16*1024*1024)throw new IOException("响应过大");}}
        JSONObject json;
        try{json=new JSONObject(new String(b.toByteArray(),StandardCharsets.UTF_8));}
        catch(Exception e){throw new IOException("OpenList 未返回有效 JSON，HTTP "+status);}
        int code=json.optInt("code",status);
        if(status==401||code==401)throw new IOException("OpenList 401: "+json.optString("message","登录已失效"));
        if(status<200||status>=300||code!=200) {
            String message=json.optString("message","请求失败");
            if(isFileExists(code,message))throw new FileExistsException();
            throw new IOException("OpenList "+code+": "+message);
        }
        return json;
    }
    private JSONObject request(String method,String route,JSONObject payload) throws Exception {
        HttpURLConnection c=open(method,route);
        try {
            if(payload!=null){byte[] bytes=payload.toString().getBytes(StandardCharsets.UTF_8); c.setDoOutput(true); c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=c.getOutputStream()){out.write(bytes);}}
            return response(c);
        } finally {c.disconnect();running=null;}
    }
    public static String passwordHash(String password)throws Exception{
        byte[] h=MessageDigest.getInstance("SHA-256").digest((password+"-https://github.com/alist-org/alist").getBytes(StandardCharsets.UTF_8));
        StringBuilder b=new StringBuilder();for(byte x:h)b.append(String.format(Locale.ROOT,"%02x",x&255));return b.toString();
    }
    public String login(String username,String password,String otp)throws Exception{
        return loginHash(username,passwordHash(password),otp);
    }
    String loginHash(String username,String hash,String otp)throws Exception{
        if(!hash.matches("[0-9a-f]{64}"))throw new IOException("无效的登录凭据");
        token="";
        JSONObject data=request("POST","/api/auth/login/hash",new JSONObject().put("username",username).put("password",hash).put("otp_code",otp)).getJSONObject("data");
        token=data.getString("token");try{
            JSONObject me=request("GET","/api/me",null).getJSONObject("data");
            if(me.optInt("role",-1)==1)throw new IOException("访客不能创建分享");
            home=me.optString("base_path","/");if(!home.startsWith("/"))throw new IOException("无效的用户根目录");
            return me.optString("username",username);
        }catch(Exception e){token="";throw e;}
    }
    /** New activity has its own request/cancel state. Credentials are never serialized. */
    OpenListClient sessionCopy() throws Exception {
        if(!loggedIn()) throw new IOException("请先登录 OpenList");
        OpenListClient copy=new OpenListClient(base);
        copy.token=token;copy.home=home;
        return copy;
    }
    public boolean loggedIn(){ return !token.isEmpty(); }
    public void logout(){token="";home="/";}
    public JSONArray list(String path,int page,int limit,boolean refresh)throws Exception{
        JSONObject data=request("POST","/api/fs/list",new JSONObject().put("path",path).put("page",page).put("per_page",limit).put("refresh",refresh).put("password","")).getJSONObject("data");
        JSONArray entries=data.optJSONArray("content");return entries==null?new JSONArray():entries;
    }
    public void mkdir(String path)throws Exception{
        request("POST","/api/fs/mkdir",new JSONObject().put("path",path));
    }
    public void upload(String path,InputStream in,long length,Progress progress)throws Exception{
        upload(path,in,length,progress,false);
    }
    void upload(String path,InputStream in,long length,Progress progress,boolean overwrite)throws Exception{
        HttpURLConnection c=open("PUT","/api/fs/put");
        try{
            c.setDoOutput(true);c.setRequestProperty("Content-Type","application/octet-stream");
            c.setRequestProperty("File-Path",encodePath(path));
            c.setRequestProperty("As-Task","false");c.setRequestProperty("Overwrite",Boolean.toString(overwrite));
            if(length>=0)c.setFixedLengthStreamingMode(length);else c.setChunkedStreamingMode(65536);
            try(OutputStream out=c.getOutputStream()){
                byte[] buf=new byte[65536];int n;long sent=0;while((n=in.read(buf))!=-1){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("上传取消");
                    out.write(buf,0,n);sent+=n;if(progress!=null)progress.update(sent,length);
                }
            }
            response(c);
        }finally{c.disconnect();running=null;}
    }
    /** FS API paths are relative to the user's base, share API expects absolute storage paths. */
    String sharePath(String path) {
        String root=home.equals("/")?"":home.replaceAll("/+$","");
        return root+(path.equals("/")?"/":path);
    }
    public String createShare(List<String> paths,String pwd,int days,int maxAccess)throws Exception{
        if(paths.isEmpty())throw new IOException("请先选择文件");
        JSONArray files=new JSONArray();for(String p:paths)files.put(sharePath(p));
        Object expires=JSONObject.NULL;
        if(days>0){SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",Locale.US);fmt.setTimeZone(TimeZone.getTimeZone("UTC"));expires=fmt.format(new Date(System.currentTimeMillis()+days*86400000L));}
        JSONObject body=new JSONObject().put("files",files).put("expires",expires).put("pwd",pwd).put("max_accessed",maxAccess).put("disabled",false).put("accessed",0);
        JSONObject result=request("POST","/api/share/create",body).getJSONObject("data");
        String id=result.getString("id");if(id.isEmpty()||id.contains("/")||id.contains("?")||id.contains("#"))throw new IOException("服务器返回的分享 ID 无效");
        return base+"/@s/"+encodePath(id);
    }
}
