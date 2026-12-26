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
    private TextView title, status, pathLabel;
    private EditText address,username,password,otp;
    private Button upload, refresh, up, share, next, previous, mkdir, cancel, logout;
    private ProgressBar progress;
    private OpenListClient client;
    private String path="/", account="";
    private int page=1;
    private boolean hasMore=false,busy=false;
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
    @Override public void onCreate(Bundle state){super.onCreate(state);showLogin();}
    private void screen(){
        root=vertical();root.setPadding(dp(16),dp(12),dp(16),dp(12));setContentView(root);
        title=label("OpenList 直连",24);root.addView(title);
        status=label("",14);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }
    private void showLogin(){
        screen();
        upload=null; rows=null; progress=null;
        root.addView(label("连接你的 OpenList 服务，直接上传文件及创建可撤销、可设置期限的分享链接。无需配置 WebDAV。",15));
        address=field("https://你的 OpenList 地址（可含子路径）",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        username=field("OpenList 用户名",InputType.TYPE_CLASS_TEXT);
        password=field("密码",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        otp=field("两步验证码（未开启可留空）",InputType.TYPE_CLASS_NUMBER);
        android.content.SharedPreferences prefs=getSharedPreferences("openlist_connection",MODE_PRIVATE);
        address.setText(prefs.getString("address",""));username.setText(prefs.getString("username",""));
        root.addView(address);root.addView(username);root.addView(password);root.addView(otp);
        root.addView(button("连接 OpenList",this::connect));root.addView(status);
        root.addView(label("建议 HTTPS。密码和登录令牌仅保留在本次连接中，退出后须重新登录。",13));
    }
    private void connect(){
        if(busy)return;
        try{
            final OpenListClient candidate=new OpenListClient(address.getText().toString());
            final String user=username.getText().toString().trim(),pwd=password.getText().toString(),code=otp.getText().toString().trim();
            if(user.isEmpty()||pwd.isEmpty()){status.setText("请输入用户名和密码");return;}
            Runnable login=()->{
                client=candidate;
                task("正在连接…",()->{
                    final String authenticated=candidate.login(user,pwd,code);
                    uiResult(()->{
                        account=authenticated;
                        getSharedPreferences("openlist_connection",MODE_PRIVATE).edit().putString("address",candidate.address()).putString("username",user).apply();
                        password.setText("");otp.setText("");path="/";page=1;selected.clear();lastUploaded.clear();showBrowser();load(false);
                    });
                });
            };
            if(candidate.secure())login.run();
            else new AlertDialog.Builder(this).setTitle("HTTP 非加密连接").setMessage("HTTP 可能暴露你的登录凭据及文件。仅在你信任的局域网内继续，公网请使用 HTTPS。").setNegativeButton("取消",null).setPositiveButton("继续连接",(d,w)->login.run()).show();
        }catch(Exception e){status.setText(e.getMessage());}
    }
    private void showBrowser(){
        screen();
        root.addView(label(account+" · "+client.address(),14));
        pathLabel=label(path,17);root.addView(pathLabel);
        controls=horizontal();up=button("上一级",()->{path=OpenListClient.parent(path);page=1;selected.clear();load(false);});
        refresh=button("刷新",()->load(true));mkdir=button("新建文件夹",this::newFolder);weighted(controls,up);weighted(controls,refresh);weighted(controls,mkdir);root.addView(controls);
        LinearLayout actions=horizontal();upload=button("上传文件",this::pick);share=button("创建分享",this::shareSelected);weighted(actions,upload);weighted(actions,share);root.addView(actions);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);progress.setVisibility(View.GONE);root.addView(progress);
        LinearLayout footer=horizontal();cancel=button("取消操作",()->{cancelled=true;if(client!=null)client.cancel();status.setText("正在取消…");});logout=button("断开连接",()->{if(!busy){client.logout();client=null;showLogin();}});weighted(footer,cancel);weighted(footer,logout);root.addView(footer);
        root.addView(status);
        ScrollView scroll=new ScrollView(this);rows=vertical();scroll.addView(rows);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        LinearLayout pages=horizontal();previous=button("上一页",()->{if(page>1){page--;load(false);}});next=button("下一页",()->{if(hasMore){page++;load(false);}});weighted(pages,previous);weighted(pages,next);root.addView(pages);
        status.setText("点目录进入；勾选文件或文件夹后创建分享。");updateControls();
    }
    private void updateControls(){
        if(upload==null||rows==null)return;
        upload.setEnabled(!busy);refresh.setEnabled(!busy);up.setEnabled(!busy&&!path.equals("/"));
        mkdir.setEnabled(!busy);share.setEnabled(!busy&&!selected.isEmpty());next.setEnabled(!busy&&hasMore);previous.setEnabled(!busy&&page>1);cancel.setEnabled(busy);logout.setEnabled(!busy);
        share.setText(selected.isEmpty()?"创建分享":"创建分享 ("+selected.size()+")");
        for(int i=0;i<rows.getChildCount();i++){View row=rows.getChildAt(i);row.setEnabled(!busy);if(row instanceof LinearLayout)for(int j=0;j<((LinearLayout)row).getChildCount();j++)((LinearLayout)row).getChildAt(j).setEnabled(!busy);}
    }
    private void load(boolean refreshCache){
        if(busy||client==null)return;
        final String here=path;final int p=page;
        rows.removeAllViews(); pathLabel.setText(here+" · 第 "+p+" 页");
        task("正在读取目录…",()->{
            JSONArray fetched;
            try{fetched=client.list(here,p,PAGE_SIZE,refreshCache);}catch(IOException e){if(!refreshCache||!e.getMessage().contains("403"))throw e;fetched=client.list(here,p,PAGE_SIZE,false);}
            final JSONArray entries=fetched;
            ui(()->{
                if(!here.equals(path)||p!=page)return;
                pathLabel.setText(here+" · 第 "+p+" 页");rows.removeAllViews();hasMore=entries.length()>=PAGE_SIZE;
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
                status.setText("已读取 "+entries.length()+" 项。勾选后可分享。");updateControls();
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
        super.onActivityResult(req,result,data);if(req!=PICK||result!=RESULT_OK||data==null||client==null)return;
        ArrayList<Uri> uris=new ArrayList<>();if(data.getClipData()!=null){ClipData c=data.getClipData();for(int i=0;i<c.getItemCount();i++)uris.add(c.getItemAt(i).getUri());}else if(data.getData()!=null)uris.add(data.getData());
        if(uris.isEmpty())return;
        new AlertDialog.Builder(this).setTitle("确认上传").setMessage("上传 "+uris.size()+" 个文件至 "+path+"。同名文件不会被覆盖。").setNegativeButton("取消",null).setPositiveButton("上传",(d,w)->uploadFiles(uris)).show();
    }
    private void uploadFiles(List<Uri> uris){
        final String dest=path;lastUploaded.clear();
        task("正在上传…",()->{
            List<String> uploaded=new ArrayList<>(),errors=new ArrayList<>();
            for(Uri uri:uris){
                if(cancelled)break;
                String filename="未知文件";
                try{
                    long size=-1;
                    try(Cursor cursor=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                        if(cursor!=null&&cursor.moveToFirst()){filename=cursor.getString(0);if(!cursor.isNull(1))size=cursor.getLong(1);}
                    }
                    String remote=OpenListClient.child(dest,filename);String n=filename;final long[] last={0};
                    try(InputStream stream=getContentResolver().openInputStream(uri)){
                        if(stream==null)throw new IOException("无法读取文件");
                        client.upload(remote,stream,size,(sent,total)->{
                            if(cancelled)throw new CancellationException();
                            long now=android.os.SystemClock.elapsedRealtime();if(now-last[0]>150||sent==total){last[0]=now;ui(()->{if(progress!=null){progress.setVisibility(View.VISIBLE);progress.setIndeterminate(total<0);if(total>0)progress.setProgress((int)(sent*100.0/total));}status.setText("上传 "+n+" · "+(sent/1024)+" KB"+(total>=0?" / "+(total/1024)+" KB":""));});}
                        });
                    }
                    uploaded.add(remote);
                }catch(Exception e){errors.add(filename+": "+(e.getMessage()==null?"传输中断":e.getMessage()));}
            }
            uiResult(()->{
                lastUploaded.addAll(uploaded);selected.clear();selected.addAll(uploaded);
                String message="成功 "+uploaded.size()+" / "+uris.size()+" 项"+(cancelled?"（已取消）":"");
                if(!errors.isEmpty())message+="\n"+android.text.TextUtils.join("\n",errors);
                AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("上传结果").setMessage(message).setNegativeButton("完成",(d,w)->load(false));
                if(!uploaded.isEmpty())dialog.setPositiveButton("分享已上传文件",(d,w)->shareDialog(new ArrayList<>(uploaded)));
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
    private void task(String message,Work work){
        if(busy)return;busy=true;cancelled=false;final long serial=++taskCounter;status.setText(message);updateControls();
        workers.execute(()->{
            // Each success callback is posted after this completion so follow-up directory refresh can start.
            try{work.run();}catch(Exception e){ui(()->status.setText(cancelled?"已取消":(e.getMessage()==null?"操作失败":e.getMessage())));}
            finally{ui(()->{if(taskCounter==serial){busy=false;if(progress!=null)progress.setVisibility(View.GONE);updateControls();}});}
        });
    }
    @Override protected void onDestroy(){cancelled=true;if(client!=null)client.cancel();workers.shutdownNow();super.onDestroy();}
}
