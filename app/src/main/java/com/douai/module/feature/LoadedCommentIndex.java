package com.douai.module.feature;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Ephemeral snapshot of the current panel. Only previously displayed replies survive a fold. */
final class LoadedCommentIndex {
    static final int LIMIT=500, TEXT_LIMIT=1024, SCAN_LIMIT=1200;
    private static final Pattern ID=Pattern.compile("[1-9][0-9]{0,79}");
    static boolean id(String value) { return value!=null && ID.matcher(value).matches(); }
    static Long timestamp(Object value){return value instanceof Number&&((Number)value).longValue()>0?((Number)value).longValue():null;}
    static final class Row {
        final String id,root,text,asr,direct,author,translation;
        final int position;
        final int media;
        final String authorUid;
        final Boolean authorPublished,authorDigged;
        final Long likes,created;
        final long[] times;
        private final byte[] clippedBodyDigest;
        Row(String id,String root,String text,String asr,int position) {
            this(id,root,text,asr,position,0,"",null,null,null,null);
        }
        Row(String id,String root,String text,String asr,int position,int media,String authorUid,Boolean authorPublished,Boolean authorDigged,Long likes,Long created) {
            this(id,root,text,asr,position,media,authorUid,authorPublished,authorDigged,likes,created,CommentSegments.NONE);
        }
        Row(String id,String root,String text,String asr,int position,int media,String authorUid,Boolean authorPublished,Boolean authorDigged,Long likes,Long created,long[] times) {
            this(id,root,text,asr,position,media,authorUid,authorPublished,authorDigged,likes,created,times,
                    root,"","");
        }
        Row(String id,String root,String text,String asr,int position,int media,String authorUid,Boolean authorPublished,
            Boolean authorDigged,Long likes,Long created,long[] times,String direct,String author,String translation) {
            this.id=id;this.root=root;this.text=clip(text);this.asr=clip(asr);this.position=position;
            clippedBodyDigest = text != null && text.length() > TEXT_LIMIT ? digest(text) : null;
            this.media=media;this.authorUid=authorUid;this.authorPublished=authorPublished;this.authorDigged=authorDigged;this.likes=likes;this.created=created;
            this.times=position<0 || times.length==0 ? CommentSegments.NONE : times.clone();
            this.direct=direct;
            this.author=clip(author);
            this.translation=position<0?"":clip(translation);
        }
        Row folded(){return new Row(id,root,text,asr,-1,media,authorUid,authorPublished,authorDigged,likes,created,
                CommentSegments.NONE,direct,author,"");}
        private static String clip(String value) {
            if (value == null) return "";
            if (value.length() <= TEXT_LIMIT) return value;
            int end = TEXT_LIMIT;
            if (Character.isSurrogatePair(value.charAt(end - 1), value.charAt(end))) end--;
            return value.substring(0, end);
        }
        // Detect edits past the indexed excerpt without retaining the rest of a long comment.
        private static byte[] digest(String value) {
            try { return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)); }
            catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        }
        boolean clipped() { return clippedBodyDigest != null; }
        boolean sameBody(Row other) {
            return text.equals(other.text) && Arrays.equals(clippedBodyDigest, other.clippedBodyDigest);
        }
        boolean translationHit(String query) {
            if (translation.isEmpty()) return false;
            if (query.isEmpty()) return text.isEmpty() && asr.isEmpty();
            String key = query.toLowerCase(Locale.ROOT);
            return !text.toLowerCase(Locale.ROOT).contains(key) && !asr.toLowerCase(Locale.ROOT).contains(key)
                    && translation.toLowerCase(Locale.ROOT).contains(key);
        }
        String match(String query) {
            String q=query.toLowerCase(Locale.ROOT);
            for(String s:new String[]{text,asr,translation}) {
                int at=s.toLowerCase(Locale.ROOT).indexOf(q);
                if(at>=0 && !s.isEmpty()) {
                    int from=Math.max(0,Math.min(s.length(),at)-24), end=Math.min(s.length(),from+110);
                    return (from>0?"…":"")+s.substring(from,end)+(end<s.length()?"…":"");
                }
            }
            return "";
        }
    }
    private final LinkedHashMap<String,Row> rows=new LinkedHashMap<>();
    private long generation;
    private boolean active,limited;
    long open(String account,String work) { close(); active=id(account)&&id(work); return generation; }
    void close() { generation++;active=false;rows.clear();limited=false; }
    void refresh(long token) { if(active && token==generation) {rows.clear();limited=false;} }
    long token() {return generation;}
    void update(long token,List<Row> visible,boolean incomplete) {
        if(!active || generation!=token)return;
        LinkedHashMap<String,Row> next=new LinkedHashMap<>();
        limited=incomplete;
        for(Row row:visible) {
            if(!id(row.id))continue;
            if(next.containsKey(row.id))continue;
            if(next.size()>=LIMIT){limited=true;break;}
            next.put(row.id,row);
        }
        for(Row old:rows.values()) {
            if(old.root.isEmpty() || !next.containsKey(old.root) || next.containsKey(old.id))continue;
            if(next.size()>=LIMIT){limited=true;break;}
            next.put(old.id,old.folded());
        }
        rows.clear(); rows.putAll(next);
    }
    List<Row> find(String query) {
        List<Row> result=new ArrayList<>();
        for(Row row:rows.values()) if(query.isEmpty() || !row.match(query).isEmpty())result.add(row);
        return result;
    }
    List<Row> find(String query,int media,boolean author,boolean digged,int sort){
        List<Row> result=find(query);
        result.removeIf(r->media!=0&&(r.media&media)==0 || author&&!Boolean.TRUE.equals(r.authorPublished) || digged&&!Boolean.TRUE.equals(r.authorDigged));
        if(sort!=0)result.sort((a,b)->{
            Long x=sort==1?a.likes:a.created,y=sort==1?b.likes:b.created;
            if(x==null)return y==null?0:1;
            if(y==null)return -1;
            return sort==3?Long.compare(x,y):Long.compare(y,x);
        }); // List.sort is stable: ties retain the panel's original order, including folded replies.
        return result;
    }
    int size(){return rows.size();}
    boolean partial(){return limited;}
}
