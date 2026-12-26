package ca.pkay.rcloneexplorer.openlist;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Process;
import java.util.*;

/** Reads only file URIs explicitly granted by an Android share intent; never reads EXTRA_TEXT. */
final class OpenListShareInput {
    static final int MAX_FILES=256;
    static final int MAX_TOTAL_URI_CHARS=128*1024;
    interface GrantCheck { boolean canRead(Uri uri); }
    static final class Result {
        final ArrayList<Uri> files;
        final int rejected;
        final String error;
        Result(ArrayList<Uri> files,int rejected,String error){
            this.files=files;this.rejected=rejected;this.error=error;
        }
    }
    static boolean isShare(Intent intent) {
        return intent!=null&&(Intent.ACTION_SEND.equals(intent.getAction())||Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction()));
    }
    static boolean contentUri(Uri uri) {
        return uri!=null&&"content".equals(uri.getScheme())&&uri.getAuthority()!=null&&!uri.getAuthority().isEmpty()
            && uri.toString().length()<=8192;
    }
    static boolean hasGrant(Context context,Uri uri) {
        if(!contentUri(uri))return false;
        try {
            return context.checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ==PackageManager.PERMISSION_GRANTED;
        }catch(RuntimeException e){return false;}
    }
    static Result parse(Context context,Intent intent){return parse(intent,uri->hasGrant(context,uri));}
    static Result parse(Intent intent,GrantCheck grants) {
        if(!isShare(intent)) return new Result(new ArrayList<>(),0,"请从系统分享菜单选择文件。");
        LinkedHashSet<Uri> candidates=new LinkedHashSet<>();
        int rejected=0;
        try {
            if(Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())){
                ArrayList<?> streams=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if(streams!=null)for(Object item:streams){
                    if(item instanceof Uri)candidates.add((Uri)item);else rejected++;
                    if(candidates.size()+rejected>MAX_FILES)return tooMany();
                }
            }else{
                Object item=intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if(item instanceof Uri)candidates.add((Uri)item);else if(item!=null)rejected++;
            }
            ClipData clip=intent.getClipData();
            if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
                Uri uri=clip.getItemAt(i).getUri();
                if(uri!=null)candidates.add(uri); // Text-only clip items are not files.
                if(candidates.size()+rejected>MAX_FILES)return tooMany();
            }
        }catch(RuntimeException e){return new Result(new ArrayList<>(),0,"无法读取分享文件，请重新选择文件。");}
        ArrayList<Uri> accepted=new ArrayList<>();int totalChars=0;
        for(Uri uri:candidates) {
            if(contentUri(uri)&&grants.canRead(uri)){
                totalChars+=uri.toString().length();
                if(totalChars>MAX_TOTAL_URI_CHARS)return tooMany();
                accepted.add(uri);
            }else rejected++;
        }
        String error=accepted.isEmpty()?"未收到有读取权限的文件。请在文件管理器中选中文件后重新分享；不支持仅分享文字或网址。":"";
        return new Result(accepted,rejected,error);
    }
    private static Result tooMany(){
        return new Result(new ArrayList<>(),0,"一次最多分享 "+MAX_FILES+" 个文件，请分批上传。");
    }
}
