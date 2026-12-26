package ca.pkay.rcloneexplorer.openlist;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Standalone direct OpenList screen integrated in the Round Sync navigation drawer. */
public class OpenListActivity extends Activity {
    private LinearLayout root, controls, rows;
    private TextView title, status, pathLabel, pendingInfo;
    private EditText address,username,password,otp;
    private CheckBox rememberPassword;
    private Button connectButton,forgetButton;
    private OpenListCredentialStore credentials;
    private OpenListCredentialStore.Login savedLogin;
    private boolean autoRecoveryAttempted;
    private static long authEpoch;
    private Button upload, refresh, up, share, next, previous, mkdir, cancel, logout, discardPending;
    private ProgressBar progress;
    private OpenListClient client;
    private String path="/", account="";
    private int page=1;
    private boolean hasMore=false,busy=false,directoryReady=false;
    // Shared only in this app process, never written to preferences, bundle, logs or files.
    private static final class Remembered {
        final OpenListClient snapshot; final String account;
        Remembered(OpenListClient snapshot,String account){this.snapshot=snapshot;this.account=account;}
    }
    private static volatile Remembered remembered;
    private Remembered activeSession;
    private final ArrayList<Uri> pending=new ArrayList<>();
    private int pendingRejected=0;
    private final Map<Uri,String> pendingNames=new HashMap<>();
    private long taskCounter=0;
    private volatile boolean cancelled;
    private final ExecutorService workers=Executors.newSingleThreadExecutor();
    private final LinkedHashSet<String> selected=new LinkedHashSet<>();
    private final List<String> lastUploaded=new ArrayList<>();
    private static final int PICK=101;
    private static final int PAGE_SIZE=100;
    private int dp(int d){return (int)(d*getResources().getDisplayMetrics().density+.5f);}
    private LinearLayout vertical(){ LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l; }
    private LinearLayout horizontal(){ LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(android.view.Gravity.CENTER_VERTICAL);return l; }
    private TextView label(String text,int size){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setPadding(dp(4),dp(5),dp(4),dp(5));return t;}
    private Button button(String text,Runnable run){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setOnClickListener(v->run.run());return b;}
    private void weighted(LinearLayout row,View v){row.addView(v,new LinearLayout.LayoutParams(0,-2,1f));}
    private EditText field(String hint,int type){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);e.setInputType(type);return e;}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        credentials=new OpenListCredentialStore(this);
        if(state!=null&&state.containsKey("pending")) {
            ArrayList<Uri> restored=state.getParcelableArrayList("pending");
            if(restored!=null)pending.addAll(restored);
            ArrayList<String> names=state.getStringArrayList("pendingNames");
            if(names!=null&&names.size()==pending.size())for(int i=0;i<names.size();i++)
                if(names.get(i)!=null)pendingNames.put(pending.get(i),names.get(i));
            pendingRejected=state.getInt("pendingRejected",0);
            Remembered old=remembered;
            if(old!=null&&old.snapshot.address().equals(state.getString("sessionAddress"))
                    &&old.account.equals(state.getString("sessionAccount"))){
                path=state.getString("path","/");page=Math.max(1,state.getInt("page",1));
            }
        }else if(OpenListShareInput.isShare(getIntent())){
            OpenListShareInput.Result input=OpenListShareInput.parse(this,getIntent());
            pending.addAll(input.files);pendingRejected=input.rejected;
            if(pending.isEmpty()){
                screen();root.addView(label(input.error,16));root.addView(button("返回",this::finish));
                return;
            }
        }
        Remembered session=remembered;
        if(session!=null){
            try{
                client=session.snapshot.sessionCopy();activeSession=session;account=session.account;
                showBrowser();load(false);return;
            }catch(Exception ignored){if(remembered==session)remembered=null;}
        }
        // The server must be selected and authenticated before a directory can be chosen.
        path="/";page=1;showLogin();autoConnect();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putParcelableArrayList("pending",new ArrayList<>(pending));
        ArrayList<String> names=new ArrayList<>();for(Uri uri:pending)names.add(pendingNames.get(uri));
        out.putStringArrayList("pendingNames",names);
        out.putInt("pendingRejected",pendingRejected);out.putString("path",path);out.putInt("page",page);
        if(activeSession!=null){out.putString("sessionAddress",activeSession.snapshot.address());out.putString("sessionAccount",activeSession.account);}
        super.onSaveInstanceState(out);
    }
    @Override protected void onResume(){
        super.onResume();
        if(!busy&&activeSession!=null&&activeSession!=remembered&&!isFinishing()){
            clearSession();showLogin();status.setText("连接已断开，请重新登录。");
        }
    }
    @Override public void onBackPressed(){
        if(!busy&&pending.isEmpty()){super.onBackPressed();return;}
        new AlertDialog.Builder(this).setTitle(busy?"退出当前操作？":"放弃待上传文件？")
            .setMessage(busy?"退出会尝试取消正在进行的传输，已经上传成功的文件不会删除。":"尚未上传的文件不会发送到服务器，也不会从手机删除。")
            .setNegativeButton("继续",null).setPositiveButton("退出",(d,w)->finish()).show();
    }
    private void clearSession(){
        Remembered session=activeSession;
        if(session!=null&&remembered==session){remembered=null;session.snapshot.logout();}
        if(client!=null){client.cancel();client.logout();}
        client=null;activeSession=null;account="";path="/";page=1;directoryReady=false;selected.clear();
    }
    private String pendingMessage(){
        return "已接收 "+pending.size()+" 个待上传文件"+(pendingRejected>0?"（"+pendingRejected+" 个没有读取权限或不支持，已忽略）":"")
            +"。请浏览并选择目标目录，再确认上传。";
    }
    private void addPendingPanel(){
        pendingInfo=label("",14);root.addView(pendingInfo);
        discardPending=button("取消待上传文件",()->{pending.clear();pendingNames.clear();pendingRejected=0;updatePendingPanel();updateControls();});
        root.addView(discardPending);updatePendingPanel();
    }
    private void updatePendingPanel(){
        if(pendingInfo==null||discardPending==null)return;
        boolean visible=!pending.isEmpty();
        if(title!=null)title.setText(visible?"上传到 OpenList":"OpenList 直连");
        pendingInfo.setVisibility(visible?View.VISIBLE:View.GONE);
        discardPending.setVisibility(visible?View.VISIBLE:View.GONE);
        discardPending.setEnabled(!busy);
        if(visible)pendingInfo.setText(pendingMessage());
    }
    private void screen(){screen(false);}
    private void screen(boolean scrollable){
        root=vertical();root.setPadding(dp(16),dp(12),dp(16),dp(12));
        if(scrollable){ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.addView(root);setContentView(scroll);}
        else setContentView(root);
        title=label(pending.isEmpty()?"OpenList 直连":"上传到 OpenList",24);root.addView(title);
        status=label("",14);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }
    private void showLogin(){
        screen(true);
        upload=null; rows=null; progress=null; directoryReady=false;
        addPendingPanel();
        root.addView(label("连接你的 OpenList 服务，上传文件、创建分享链接。",15));
        address=field("https://你的 OpenList 地址（可含子路径）",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        username=field("OpenList 用户名",InputType.TYPE_CLASS_TEXT);
        password=field("密码",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        otp=field("两步验证码（未开启可留空）",InputType.TYPE_CLASS_NUMBER);
        password.setSaveEnabled(false);otp.setSaveEnabled(false);
        SharedPreferences prefs=getSharedPreferences("openlist_connection",MODE_PRIVATE);
        savedLogin=credentials.read();
        address.setText(savedLogin==null?prefs.getString("address",""):savedLogin.address);
        username.setText(savedLogin==null?prefs.getString("username",""):savedLogin.username);
        if(savedLogin!=null)password.setHint("已记住密码（可留空）");
        root.addView(address);root.addView(username);root.addView(password);root.addView(otp);
        rememberPassword=new CheckBox(this);rememberPassword.setText("记住密码，下次自动登录");
        rememberPassword.setChecked(savedLogin!=null||prefs.getBoolean("remember_login",true));root.addView(rememberPassword);
        connectButton=button("连接 OpenList",this::connect);root.addView(connectButton);
        forgetButton=button("清除记住的密码",()->{
            if(busy)return;
            ++authEpoch;credentials.forget();savedLogin=null;rememberPassword.setChecked(false);
            prefs.edit().putBoolean("remember_login",false).apply();
            password.setText("");password.setHint("密码");forgetButton.setVisibility(View.GONE);
            status.setText("已清除本机保存的登录凭据。");
        });root.addView(forgetButton);forgetButton.setVisibility(savedLogin==null?View.GONE:View.VISIBLE);
        root.addView(status);
        root.addView(label("仅 HTTPS 支持记住密码。登录凭据在本机加密保存，不参与备份；两步验证码不会保存。",13));
        updateControls();
    }
    private void autoConnect(){
        if(busy||autoRecoveryAttempted)return;
        savedLogin=credentials.read();
        if(savedLogin==null)return;
        try{
            OpenListCredentialStore.Login login=savedLogin;
            OpenListClient candidate=new OpenListClient(login.address);
            if(!candidate.secure())return;
            autoRecoveryAttempted=true;
            authenticate(candidate,login.username,login.hash,"",true,true);
        }catch(Exception e){status.setText("自动登录失败，请手动连接。");}
    }
    private void connect(){
        if(busy)return;
        try{
            final OpenListClient candidate=new OpenListClient(address.getText().toString());
            final String user=username.getText().toString().trim(),pwd=password.getText().toString(),code=otp.getText().toString().trim();
            String hash;
            savedLogin=credentials.read();
            if(user.isEmpty()){status.setText("请输入用户名和密码");return;}
            if(!pwd.isEmpty())hash=OpenListClient.passwordHash(pwd);
            else if(savedLogin!=null&&savedLogin.matches(candidate.address(),user))hash=savedLogin.hash;
            else{status.setText("请输入用户名和密码");return;}
            final boolean save=rememberPassword.isChecked()&&candidate.secure();
            Runnable login=()->{autoRecoveryAttempted=false;authenticate(candidate,user,hash,code,save,false);};
            if(candidate.secure())login.run();
            else new AlertDialog.Builder(this).setTitle("HTTP 非加密连接").setMessage("HTTP 可能暴露你的登录凭据及文件。仅在你信任的局域网内继续，公网请使用 HTTPS。此连接不会记住密码。").setNegativeButton("取消",null).setPositiveButton("继续连接",(d,w)->login.run()).show();
        }catch(Exception e){status.setText(e.getMessage());}
    }
    private void authenticate(OpenListClient candidate,String user,String hash,String code,boolean save,boolean automatic){
        long epoch=++authEpoch;
        client=candidate;
        task(automatic?"正在自动登录…":"正在连接…",()->{
            try{
                final String authenticated=candidate.loginHash(user,hash,code);
                final Remembered newSession=new Remembered(candidate.sessionCopy(),authenticated);
                uiResult(()->{
                    if(epoch!=authEpoch){candidate.logout();newSession.snapshot.logout();status.setText("登录已取消，请重新连接。");return;}
                    Remembered previous=remembered;
                    remembered=newSession;activeSession=newSession;
                    if(previous!=null)previous.snapshot.logout();
                    account=authenticated;
                    boolean stored=true;
                    if(save){
                        try{credentials.save(new OpenListCredentialStore.Login(candidate.address(),user,hash));}
                        catch(Exception e){credentials.forget();stored=false;}
                    }else credentials.forget();
                    getSharedPreferences("openlist_connection",MODE_PRIVATE).edit()
                        .putString("address",candidate.address()).putString("username",user).putBoolean("remember_login",save).apply();
                    password.setText("");otp.setText("");savedLogin=null;path="/";page=1;selected.clear();lastUploaded.clear();
                    showBrowser();load(false);
                    if(!stored)Toast.makeText(this,"登录成功，但本机无法加密保存密码。",Toast.LENGTH_LONG).show();
                });
            }catch(Exception e){
                candidate.logout();
                // Never print server login errors, which may echo sensitive input.
                uiResult(()->{
                    if(epoch!=authEpoch)return;
                    status.setText(automatic?"自动登录失败，请检查网络，或输入两步验证码后重试。":"登录失败，请检查账号、密码、验证码或网络。");
                });
            }
        });
    }
    private void reconnectExpired(){
        clearSession();showLogin();status.setText("登录已过期，待上传文件仍保留。");
        autoConnect();
    }
    private void showBrowser(){
        screen();
        root.addView(label(account+" · "+client.address(),14));
        addPendingPanel();
        pathLabel=label(path,17);root.addView(pathLabel);
        controls=horizontal();up=button("上一级",()->{path=OpenListClient.parent(path);page=1;selected.clear();load(false);});
        refresh=button("刷新",()->load(true));mkdir=button("新建文件夹",this::newFolder);weighted(controls,up);weighted(controls,refresh);weighted(controls,mkdir);root.addView(controls);
        LinearLayout actions=horizontal();upload=button("上传文件",()->{if(pending.isEmpty())pick();else confirmUpload(new ArrayList<>(pending));});share=button("创建分享",this::shareSelected);weighted(actions,upload);weighted(actions,share);root.addView(actions);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);progress.setVisibility(View.GONE);root.addView(progress);
        LinearLayout footer=horizontal();cancel=button("取消操作",()->{cancelled=true;if(client!=null)client.cancel();status.setText("正在取消…");});logout=button("退出账号",()->{if(!busy){++authEpoch;credentials.forget();getSharedPreferences("openlist_connection",MODE_PRIVATE).edit().putBoolean("remember_login",false).apply();clearSession();showLogin();status.setText("已退出并清除本机保存的密码。");}});weighted(footer,cancel);weighted(footer,logout);root.addView(footer);
        root.addView(status);
        ScrollView scroll=new ScrollView(this);rows=vertical();scroll.addView(rows);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        LinearLayout pages=horizontal();previous=button("上一页",()->{if(page>1){page--;load(false);}});next=button("下一页",()->{if(hasMore){page++;load(false);}});weighted(pages,previous);weighted(pages,next);root.addView(pages);
        status.setText(pending.isEmpty()?"点目录进入；勾选文件或文件夹后创建分享。":"点目录进入；选择目标目录并确认上传。");updateControls();
    }
    private void updateControls(){
        updatePendingPanel();
        if(upload==null||rows==null){
            if(connectButton!=null){connectButton.setEnabled(!busy);forgetButton.setEnabled(!busy);
                address.setEnabled(!busy);username.setEnabled(!busy);password.setEnabled(!busy);otp.setEnabled(!busy);rememberPassword.setEnabled(!busy);}
            return;
        }
        upload.setText(pending.isEmpty()?"上传文件":"上传到此目录 ("+pending.size()+")");
        upload.setEnabled(!busy&&directoryReady);refresh.setEnabled(!busy);up.setEnabled(!busy&&!path.equals("/"));
        mkdir.setEnabled(!busy&&directoryReady);share.setEnabled(!busy&&!selected.isEmpty());next.setEnabled(!busy&&hasMore);previous.setEnabled(!busy&&page>1);cancel.setEnabled(busy);logout.setEnabled(!busy);
        share.setText(selected.isEmpty()?"创建分享":"创建分享 ("+selected.size()+")");
        for(int i=0;i<rows.getChildCount();i++){View row=rows.getChildAt(i);row.setEnabled(!busy);if(row instanceof LinearLayout)for(int j=0;j<((LinearLayout)row).getChildCount();j++)((LinearLayout)row).getChildAt(j).setEnabled(!busy);}
    }
    private void load(boolean refreshCache){
        if(busy||client==null)return;
        final String here=path;final int p=page;
        directoryReady=false;hasMore=false;rows.removeAllViews(); pathLabel.setText(here+" · 第 "+p+" 页");
        task("正在读取目录…",()->{
            JSONArray fetched;
            try{fetched=client.list(here,p,PAGE_SIZE,refreshCache);}catch(IOException e){if(!refreshCache||!e.getMessage().contains("403"))throw e;fetched=client.list(here,p,PAGE_SIZE,false);}
            final JSONArray entries=fetched;
            ui(()->{
                if(!here.equals(path)||p!=page)return;
                pathLabel.setText(here+" · 第 "+p+" 页");rows.removeAllViews();hasMore=entries.length()>=PAGE_SIZE;directoryReady=true;autoRecoveryAttempted=false;
                if(entries.length()==0)rows.addView(label("当前目录为空。",16));
                for(int i=0;i<entries.length();i++){
                    JSONObject item=entries.optJSONObject(i);if(item==null)continue;
                    try{
                        String name=item.getString("name"),full=OpenListClient.child(here,name);boolean isDir=item.optBoolean("is_dir");
                        LinearLayout row=horizontal();CheckBox check=new CheckBox(this);check.setContentDescription("选中 "+name);check.setChecked(selected.contains(full));
                        check.setOnCheckedChangeListener((v,checked)->{if(checked)selected.add(full);else selected.remove(full);updateControls();});row.addView(check);
                        Button itemButton=button((isDir?"📁  ":"📄  ")+name,()->{if(busy)return;if(isDir){path=full;page=1;selected.clear();load(false);}else check.setChecked(!check.isChecked());});itemButton.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);weighted(row,itemButton);rows.addView(row);
                    }catch(Exception e){rows.addView(label("无法读取文件名",13));}
                }
                status.setText("已读取 "+entries.length()+" 项。"+(pending.isEmpty()?"勾选后可分享。":"可以选择其他文件夹，或上传到当前目录。"));updateControls();
            });
        });
    }
    private void newFolder(){
        EditText name=field("文件夹名称",InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this).setTitle("新建文件夹").setView(name).setNegativeButton("取消",null).setPositiveButton("创建",(d,w)->{
            try{String dest=OpenListClient.child(path,name.getText().toString().trim());task("创建文件夹…",()->{client.mkdir(dest);uiResult(()->load(false));});}catch(Exception e){status.setText(e.getMessage());}
        }).show();
    }
    private void pick(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(i,PICK);
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req!=PICK||result!=RESULT_OK||data==null||client==null)return;
        LinkedHashSet<Uri> uris=new LinkedHashSet<>();
        if(data.getClipData()!=null){
            ClipData c=data.getClipData();
            for(int i=0;i<c.getItemCount();i++)if(OpenListShareInput.contentUri(c.getItemAt(i).getUri()))uris.add(c.getItemAt(i).getUri());
        }else if(OpenListShareInput.contentUri(data.getData()))uris.add(data.getData());
        if(uris.isEmpty())return;
        int totalChars=0;for(Uri uri:uris)totalChars+=uri.toString().length();
        if(uris.size()>OpenListShareInput.MAX_FILES||totalChars>OpenListShareInput.MAX_TOTAL_URI_CHARS){
            status.setText("一次最多上传 256 个文件，请分批上传。");return;
        }
        pending.addAll(uris);updateControls();
        confirmUpload(new ArrayList<>(pending));
    }
    /** Metadata lookup happens off the UI thread. Names change only the remote
     * destination, never the original document or provider URI. */
    private void confirmUpload(List<Uri> uris){
        if(busy||client==null||!directoryReady||uris.isEmpty())return;
        final String dest=path;final OpenListClient destination=client;
        final Map<Uri,String> nameSnapshot=new HashMap<>(pendingNames);
        task("正在读取文件信息…",()->{
            List<UploadItem> items=new ArrayList<>();List<String> errors=new ArrayList<>();
            for(Uri uri:uris){
                if(cancelled)break;
                try{
                    if(!OpenListShareInput.hasGrant(this,uri))throw new IOException("读取权限已失效，请重新选择或分享。");
                    FileInfo info=fileInfo(uri);
                    items.add(new UploadItem(uri,nameSnapshot.containsKey(uri)?nameSnapshot.get(uri):info.name,info.size));
                }catch(Exception e){errors.add("无法读取一个待上传文件，请重新选择或分享。");}
            }
            uiResult(()->{
                if(cancelled||items.isEmpty()){status.setText(cancelled?"已取消":"无法读取待上传文件，请重新选择或分享。");return;}
                LinearLayout box=vertical();box.setPadding(dp(18),dp(8),dp(18),dp(8));
                ScrollView scroll=new ScrollView(this);scroll.addView(box);
                box.addView(label("服务器："+destination.address()+"\n账号："+account+"\n目标目录："+dest+"\n可修改远端文件名（不改变手机文件）。同名文件将询问如何处理。",14));
                if(!errors.isEmpty())box.addView(label(errors.size()+" 项暂无法读取，仍保留待重试。",14));
                List<EditText> fields=new ArrayList<>();
                for(UploadItem item:items){
                    EditText name=field("上传后的文件名",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                    name.setText(item.name);name.setSelectAllOnFocus(true);fields.add(name);box.addView(name);
                }
                AlertDialog dialog=new AlertDialog.Builder(this).setTitle("确认上传 · 可改名").setView(scroll)
                    .setNegativeButton("取消",null).setPositiveButton("上传",null).create();
                dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                    if(busy||!directoryReady||client!=destination||!path.equals(dest)||activeSession!=remembered){dialog.dismiss();return;}
                    List<UploadItem> planned=new ArrayList<>();
                    for(int i=0;i<items.size();i++){
                        try{
                            String name=OpenListUploadPlan.checkedName(fields.get(i).getText().toString());
                            UploadItem item=items.get(i);planned.add(new UploadItem(item.uri,name,item.size));
                        }catch(IOException error){fields.get(i).setError(error.getMessage());fields.get(i).requestFocus();return;}
                    }
                    for(UploadItem item:planned)pendingNames.put(item.uri,item.name);
                    dialog.dismiss();uploadFiles(planned);
                }));
                dialog.show();
            });
        });
    }
    static final class UploadItem {
        final Uri uri;final String name;final long size;
        UploadItem(Uri uri,String name,long size){this.uri=uri;this.name=name;this.size=size;}
    }
    static final class FileInfo {
        final String name;final long size;
        FileInfo(String name,long size){this.name=name;this.size=size;}
    }
    private FileInfo fileInfo(Uri uri)throws IOException {
        String name=null;long size=-1;
        try(Cursor cursor=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()){
                int displayName=cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int length=cursor.getColumnIndex(OpenableColumns.SIZE);
                if(displayName>=0&&!cursor.isNull(displayName))name=cursor.getString(displayName);
                if(length>=0&&!cursor.isNull(length))size=cursor.getLong(length);
            }
        }catch(SecurityException e){throw new IOException("没有读取权限，请重新分享此文件。");}
        catch(Exception e){throw new IOException("无法读取文件信息，请重新选择。");}
        // Avoid sending provider-internal URI paths as filenames.
        if(name==null||name.isEmpty())throw new IOException("文件提供方未返回名称，请先保存到文件管理器后重试。");
        // Validate the edited destination name at confirmation, not the provider metadata.
        return new FileInfo(name,size);
    }
    /** Ask one file at a time, keeping controls locked while the worker waits.
     * A dismiss, lifecycle interruption, or cancellation never authorizes overwrite. */
    private OpenListUploadPlan.Choice conflictChoice(String remote,OpenListClient target)throws Exception{
        BlockingQueue<OpenListUploadPlan.Choice> result=new ArrayBlockingQueue<>(1);
        final String targetText=target.address()+"\n"+remote;
        final AlertDialog[] visible=new AlertDialog[1];
        ui(()->{
            if(cancelled||activeSession!=remembered){result.offer(OpenListUploadPlan.Choice.STOP);return;}
            AlertDialog conflict=new AlertDialog.Builder(this).setTitle("目标文件已存在")
                .setMessage(targetText+"\n\n保留两份将自动加编号，不会覆盖原文件。")
                .setPositiveButton("保留两份",(d,w)->result.offer(OpenListUploadPlan.Choice.KEEP_BOTH))
                .setNeutralButton("跳过",(d,w)->result.offer(OpenListUploadPlan.Choice.SKIP))
                .setNegativeButton("覆盖…",(d,w)->{
                    AlertDialog confirm=new AlertDialog.Builder(this).setTitle("确定覆盖这个文件？")
                        .setMessage(targetText+"\n\n覆盖会替换服务器上的原文件，可能无法恢复。")
                        .setNegativeButton("取消覆盖",(dd,ww)->result.offer(OpenListUploadPlan.Choice.STOP))
                        .setPositiveButton("确认覆盖",(dd,ww)->result.offer(OpenListUploadPlan.Choice.OVERWRITE))
                        .setOnCancelListener(dd->result.offer(OpenListUploadPlan.Choice.STOP)).create();
                    visible[0]=confirm;confirm.show();
                }).setOnCancelListener(d->result.offer(OpenListUploadPlan.Choice.STOP)).create();
            visible[0]=conflict;conflict.show();
        });
        try{
            while(!cancelled&&activeSession==remembered){
                OpenListUploadPlan.Choice choice=result.poll(250,TimeUnit.MILLISECONDS);
                if(choice!=null)return choice;
            }
            return OpenListUploadPlan.Choice.STOP;
        }finally{
            ui(()->{if(visible[0]!=null&&visible[0].isShowing())visible[0].dismiss();});
        }
    }
    private void uploadFiles(List<UploadItem> items){
        final String dest=path;final OpenListClient target=client;lastUploaded.clear();
        task("正在上传…",()->{
            List<String> uploaded=new ArrayList<>(),errors=new ArrayList<>(),skipped=new ArrayList<>();
            int successes=0;boolean authExpired=false;
            for(UploadItem item:items){
                if(cancelled)break;
                Uri uri=item.uri;String filename=item.name;
                try{
                    String remote=OpenListUploadPlan.send(dest,filename,(remotePath,overwrite)->{
                        if(cancelled||activeSession!=remembered)throw new CancellationException();
                        if(!OpenListShareInput.hasGrant(this,uri))
                            throw new IOException("读取权限已失效，请重新选择或分享。");
                        String n=remotePath.substring(remotePath.lastIndexOf('/')+1);final long[] last={0};
                        InputStream opened;
                        try{opened=getContentResolver().openInputStream(uri);}
                        catch(Exception e){throw new IOException("无法读取文件，请重新选择或分享。");}
                        try(InputStream stream=opened){
                            if(stream==null)throw new IOException("无法读取文件");
                            target.upload(remotePath,stream,item.size,(sent,total)->{
                                if(cancelled)throw new CancellationException();
                                long now=android.os.SystemClock.elapsedRealtime();if(now-last[0]>150||sent==total){
                                    last[0]=now;ui(()->{if(progress!=null){progress.setVisibility(View.VISIBLE);progress.setIndeterminate(total<0);if(total>0)progress.setProgress((int)(sent*100.0/total));}status.setText("上传 "+n+" · "+(sent/1024)+" KB"+(total>=0?" / "+(total/1024)+" KB":""));});
                                }
                            },overwrite);
                        }
                    },remotePath->conflictChoice(remotePath,target));
                    if(remote==null)skipped.add(filename);else {successes++;if(!uploaded.contains(remote))uploaded.add(remote);}
                    ui(()->{pending.remove(uri);pendingNames.remove(uri);updateControls();});
                }catch(CancellationException e){cancelled=true;break;}
                catch(Exception e){
                    String msg=e instanceof SecurityException?"无读取权限，请重新分享。":
                        e instanceof FileNotFoundException?"文件已不可读取，请重新分享。":
                        (e.getMessage()==null?"传输中断":e.getMessage());
                    if(msg.contains("content://"))msg="无法读取本地文件，请重新分享。";
                    errors.add(filename+": "+msg);
                    if(isAuthExpired(e)){authExpired=true;break;}
                }
            }
            final boolean relogin=authExpired;final int successCount=successes;
            uiResult(()->{
                lastUploaded.addAll(uploaded);selected.clear();selected.addAll(uploaded);
                String message="成功 "+successCount+" / "+items.size()+" 项"+(cancelled?"（已取消）":"");
                if(!skipped.isEmpty())message+="\n已跳过："+android.text.TextUtils.join("、",skipped);
                if(!uploaded.isEmpty())message+="\n已上传：\n"+android.text.TextUtils.join("\n",uploaded);
                if(!errors.isEmpty())message+="\n"+android.text.TextUtils.join("\n",errors);
                if(!pending.isEmpty())message+="\n剩余 "+pending.size()+" 项保留，可重试或取消。";
                if(pending.isEmpty())pendingRejected=0;
                if(relogin)message+="\n登录已失效，请重新登录后继续。";
                AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("上传结果").setMessage(message);
                if(relogin){
                    dialog.setPositiveButton("重新登录",(d,w)->reconnectExpired());
                    dialog.setOnCancelListener(d->{clearSession();showLogin();});
                }else{
                    dialog.setNegativeButton("完成",(d,w)->load(false));
                    if(!uploaded.isEmpty())dialog.setPositiveButton("分享已上传文件",(d,w)->shareDialog(new ArrayList<>(uploaded)));
                }
                dialog.show();updateControls();
            });
        });
    }
    private void shareSelected(){if(!selected.isEmpty())shareDialog(new ArrayList<>(selected));}
    private void shareDialog(List<String> paths){
        LinearLayout box=vertical();box.setPadding(dp(18),dp(8),dp(18),dp(8));
        box.addView(label("分享 "+paths.size()+" 项。持有链接的人可在有效期内访问；建议设置提取码。",14));
        EditText pwd=field("提取码（可选）",InputType.TYPE_CLASS_TEXT);box.addView(pwd);
        Spinner expires=new Spinner(this);String[] labels={"1 天","7 天","30 天","永久"};int[] durations={1,7,30,0};expires.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,labels));expires.setSelection(1);box.addView(label("有效期",14));box.addView(expires);
        EditText max=field("最大访问次数（0 = 不限）",InputType.TYPE_CLASS_NUMBER);max.setText("0");box.addView(max);
        new AlertDialog.Builder(this).setTitle("创建 OpenList 分享链接").setView(box).setNegativeButton("取消",null).setPositiveButton("创建",(d,w)->{
            try{String code=pwd.getText().toString();int days=durations[expires.getSelectedItemPosition()];int limit=Integer.parseInt(max.getText().toString().trim());if(limit<0)throw new NumberFormatException();task("正在创建分享…",()->{
                String link=client.createShare(paths,code,days,limit);uiResult(()->{
                    String result=link+(code.isEmpty()?"":"\n提取码："+code);
                    new AlertDialog.Builder(this).setTitle("分享已创建").setMessage(result).setNegativeButton("关闭",(dd,ww)->load(false)).setNeutralButton("复制",(dd,ww)->{
                        ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("OpenList 分享",result));Toast.makeText(this,"已复制链接",Toast.LENGTH_SHORT).show();load(false);
                    }).setPositiveButton("发送",(dd,ww)->{
                        Intent i=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,result);startActivity(Intent.createChooser(i,"分享链接"));load(false);
                    }).show();status.setText("分享已创建。");
                });
            });}catch(Exception e){status.setText("请输入有效的访问次数");}
        }).show();
    }
    private interface Work{void run()throws Exception;}
    private void ui(Runnable r){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())r.run();});}
    private void uiResult(Runnable r){ui(()->{busy=false;if(progress!=null)progress.setVisibility(View.GONE);updateControls();r.run();});}
    private static boolean isAuthExpired(Exception e){
        String msg=e.getMessage();return msg!=null&&(msg.startsWith("OpenList 401:")||msg.startsWith("HTTP 401"));
    }
    private void task(String message,Work work){
        if(busy)return;
        if(activeSession!=null&&activeSession!=remembered){
            clearSession();showLogin();status.setText("连接已断开，请重新登录。");return;
        }
        busy=true;cancelled=false;final long serial=++taskCounter;status.setText(message);updateControls();
        workers.execute(()->{
            // Each success callback is posted after this completion so follow-up directory refresh can start.
            try{work.run();}catch(Exception e){ui(()->{
                if(activeSession!=null&&isAuthExpired(e)){
                    busy=false;reconnectExpired();
                }else status.setText(cancelled?"已取消":(e.getMessage()==null?"操作失败":e.getMessage()));
            });}
            finally{ui(()->{if(taskCounter==serial){busy=false;if(progress!=null)progress.setVisibility(View.GONE);updateControls();}});}
        });
    }
    @Override protected void onDestroy(){cancelled=true;if(client!=null)client.cancel();workers.shutdownNow();super.onDestroy();}
}
