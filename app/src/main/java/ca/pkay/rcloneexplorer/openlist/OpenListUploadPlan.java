package ca.pkay.rcloneexplorer.openlist;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;

/** Resolves collisions, using no-overwrite for every initial/keep-both attempt. */
final class OpenListUploadPlan {
    enum Choice { KEEP_BOTH, OVERWRITE, SKIP, STOP }
    interface Upload { void run(String remote,boolean overwrite)throws Exception; }
    interface Decide { Choice choose(String remote)throws Exception; }
    static String checkedName(String name)throws IOException{
        OpenListClient.child("/",name);
        if(name.trim().isEmpty() || name.getBytes(StandardCharsets.UTF_8).length>255)
            throw new IOException("文件名为空或过长");
        for(int i=0;i<name.length();i++)if(Character.isISOControl(name.charAt(i)))
            throw new IOException("文件名含有无效字符");
        return name;
    }
    static String suffix(String name,int n)throws IOException{
        int dot=name.lastIndexOf('.');
        if(dot<=0)dot=name.length();
        String stem=name.substring(0,dot), ext=name.substring(dot);
        String suffix=" ("+n+")";
        while((stem+suffix+ext).getBytes(StandardCharsets.UTF_8).length>255){
            if(stem.isEmpty())throw new IOException("文件扩展名过长，请手动改名");
            stem=stem.substring(0,stem.offsetByCodePoints(stem.length(),-1));
        }
        return checkedName(stem+suffix+ext);
    }
    /** Returns the actual remote path, null for explicitly skipped files. */
    static String send(String directory,String name,Upload send,Decide decide)throws Exception{
        String original=OpenListClient.child(directory,checkedName(name));
        try {send.run(original,false);return original;}
        catch(OpenListClient.FileExistsException conflict){
            Choice choice=decide.choose(original);
            if(choice==Choice.SKIP)return null;
            if(choice==Choice.OVERWRITE){send.run(original,true);return original;}
            if(choice!=Choice.KEEP_BOTH)throw new CancellationException();
            for(int i=1;i<=100;i++){
                String unique=OpenListClient.child(directory,suffix(name,i));
                try{send.run(unique,false);return unique;}
                catch(OpenListClient.FileExistsException ignored){}
            }
            throw new IOException("已尝试 100 个备用名称仍重名，请手动改名");
        }
    }
}
