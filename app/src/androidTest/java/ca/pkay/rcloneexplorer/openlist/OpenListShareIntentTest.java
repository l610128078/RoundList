package ca.pkay.rcloneexplorer.openlist;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** Run on an Android device/emulator with connectedOssDebugAndroidTest. */
public final class OpenListShareIntentTest {
    private static Uri u(String name){return Uri.parse("content://fixtures.readable/"+name);}
    @Test public void exportedAliasMatchesApkAndMultipleAndOriginalRemains(){
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PackageManager pm=context.getPackageManager();
        for(String action:Arrays.asList(Intent.ACTION_SEND,Intent.ACTION_SEND_MULTIPLE)){
            Intent intent=new Intent(action).setType("application/vnd.android.package-archive").setPackage(context.getPackageName());
            List<ResolveInfo> found=pm.queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY);
            boolean direct=false,original=false;
            for(ResolveInfo info:found){
                if(info.activityInfo.name.endsWith(".OpenListUpload")){
                    direct=true;assertTrue(info.activityInfo.exported);
                    assertTrue(info.activityInfo.targetActivity.endsWith(".OpenListActivity"));
                    assertEquals("上传到 OpenList",info.loadLabel(pm).toString());
                }
                if(info.activityInfo.name.endsWith(".SharingActivity"))original=true;
            }
            assertTrue("APK entry missing for "+action,direct);
            assertTrue("original remote target removed",original);
        }
    }
    @Test public void apkSingleAndClipDataAreDeduplicated(){
        Uri apk=u("base.apk");
        Intent intent=new Intent(Intent.ACTION_SEND).setType("application/vnd.android.package-archive")
                .putExtra(Intent.EXTRA_STREAM,apk).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("file",apk));
        OpenListShareInput.Result r=OpenListShareInput.parse(intent,apk::equals);
        assertEquals(Collections.singletonList(apk),r.files);
        assertEquals(0,r.rejected);assertEquals("",r.error);
    }
    @Test public void multipleStreamsAndClipDataMergeRejectingUntrustedItems(){
        Uri a=u("a.apk"),b=u("b.txt"),c=u("c.zip"),bad=u("denied"),file=Uri.parse("file:///data/private");
        Intent intent=new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*");
        intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM,new ArrayList<>(Arrays.asList(a,b,b,bad,file)));
        ClipData clip=ClipData.newRawUri("files",b);clip.addItem(new ClipData.Item(c));intent.setClipData(clip);
        OpenListShareInput.Result r=OpenListShareInput.parse(intent,x->!bad.equals(x));
        assertEquals(Arrays.asList(a,b,c),r.files);
        assertEquals(2,r.rejected);
    }
    @Test public void clipOnlyTextOnlyNoGrantAndOversize(){
        Uri a=u("base.apk");
        Intent clipOnly=new Intent(Intent.ACTION_SEND).setType("application/octet-stream");
        clipOnly.setClipData(ClipData.newRawUri("file",a));
        assertEquals(Collections.singletonList(a),OpenListShareInput.parse(clipOnly,x->true).files);
        OpenListShareInput.Result denied=OpenListShareInput.parse(clipOnly,x->false);
        assertTrue(denied.files.isEmpty());assertFalse(denied.error.isEmpty());
        Intent text=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"https://example.invalid/");
        assertTrue(OpenListShareInput.parse(text,x->true).files.isEmpty());
        ArrayList<Uri> many=new ArrayList<>();for(int i=0;i<=OpenListShareInput.MAX_FILES;i++)many.add(u(""+i));
        Intent large=new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM,many);
        assertTrue(OpenListShareInput.parse(large,x->true).files.isEmpty());
    }
}
