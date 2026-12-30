package com.douai.module.feature;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Ephemeral snapshot of the current panel. Only previously displayed replies survive a fold. */
final class LoadedCommentIndex {
    static final int LIMIT=500, TEXT_LIMIT=1024, SCAN_LIMIT=1200;
    static boolean id(String value) {
        if(value==null || value.isEmpty() || value.length()>80 || value.charAt(0)=='0')return false;
        for(int i=0;i<value.length();i++)if(value.charAt(i)<'0' || value.charAt(i)>'9')return false;
        return true;
    }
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
        private String searchText,searchAsr,searchTranslation;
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
        private boolean sameRow(Row other) {
            return position==other.position && media==other.media && sameBody(other)
                    && asr.equals(other.asr) && translation.equals(other.translation)
                    && Objects.equals(root,other.root) && Objects.equals(direct,other.direct)
                    && author.equals(other.author) && Objects.equals(authorUid,other.authorUid)
                    && Objects.equals(authorPublished,other.authorPublished) && Objects.equals(authorDigged,other.authorDigged)
                    && Objects.equals(likes,other.likes) && Objects.equals(created,other.created) && Arrays.equals(times,other.times);
        }
        private String textKey() {
            if(searchText==null)searchText=text.toLowerCase(Locale.ROOT);
            return searchText;
        }
        private String asrKey() {
            if(searchAsr==null)searchAsr=asr.toLowerCase(Locale.ROOT);
            return searchAsr;
        }
        private String translationKey() {
            if(searchTranslation==null)searchTranslation=translation.toLowerCase(Locale.ROOT);
            return searchTranslation;
        }
        private boolean contains(String key) {
            return textKey().contains(key) || asrKey().contains(key) || translationKey().contains(key);
        }
        boolean translationHit(String query) {
            if (translation.isEmpty()) return false;
            if (query.isEmpty()) return text.isEmpty() && asr.isEmpty();
            String key = query.toLowerCase(Locale.ROOT);
            return !textKey().contains(key) && !asrKey().contains(key) && translationKey().contains(key);
        }
        String match(String query) {
            String q=query.toLowerCase(Locale.ROOT);
            int at;
            if(!text.isEmpty() && (at=textKey().indexOf(q))>=0)return excerpt(text,at);
            if(!asr.isEmpty() && (at=asrKey().indexOf(q))>=0)return excerpt(asr,at);
            if(!translation.isEmpty() && (at=translationKey().indexOf(q))>=0)return excerpt(translation,at);
            return "";
        }
        private static String excerpt(String s,int at) {
            if(s.length()<=110 && at<=24)return s;
            int from=Math.max(0,Math.min(s.length(),at)-24), end=Math.min(s.length(),from+110);
            return (from>0?"…":"")+s.substring(from,end)+(end<s.length()?"…":"");
        }
    }
    private LinkedHashMap<String,Row> rows=new LinkedHashMap<>();
    private long generation;
    private boolean active,limited;
    long open(String account,String work) { close(); active=id(account)&&id(work); return generation; }
    void close() { generation++;active=false;rows.clear();limited=false; }
    void refresh(long token) { if(active && token==generation) {rows.clear();limited=false;} }
    long token() {return generation;}
    boolean stillVisible(Row original) {
        Row current=rows.get(original.id);
        return current!=null && current.position>=0 && current.root.equals(original.root) && current.sameBody(original);
    }
    void update(long token,List<Row> visible,boolean incomplete) {
        if(!active || generation!=token)return;
        LinkedHashMap<String,Row> next=new LinkedHashMap<>();
        limited=incomplete;
        for(Row row:visible) {
            if(!id(row.id))continue;
            if(next.containsKey(row.id))continue;
            if(next.size()>=LIMIT){limited=true;break;}
            Row old=rows.get(row.id);
            next.put(row.id,old!=null && old.sameRow(row)?old:row);
        }
        for(Row old:rows.values()) {
            if(old.root.isEmpty() || !next.containsKey(old.root) || next.containsKey(old.id))continue;
            if(next.size()>=LIMIT){limited=true;break;}
            next.put(old.id,old.position<0?old:old.folded());
        }
        rows=next;
    }
    List<Row> find(String query) {
        return find(query,0,false,false,0);
    }
    List<Row> find(String query,int media,boolean author,boolean digged,int sort){
        String key=query.toLowerCase(Locale.ROOT);
        List<Row> result=new ArrayList<>();
        for(Row row:rows.values()){
            if(media!=0&&(row.media&media)==0 || author&&!Boolean.TRUE.equals(row.authorPublished)
                    || digged&&!Boolean.TRUE.equals(row.authorDigged))continue;
            if(key.isEmpty() || row.contains(key))result.add(row);
        }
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
