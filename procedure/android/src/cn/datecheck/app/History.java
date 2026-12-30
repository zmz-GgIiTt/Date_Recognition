package cn.datecheck.app;

import android.database.sqlite.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import java.io.ByteArrayOutputStream;

final class History extends SQLiteOpenHelper {
    History(Context c){this(c,"checks.db");}
    History(Context c,String name){super(c,name,null,1);}
    public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE checks (id INTEGER PRIMARY KEY, stamp TEXT, product TEXT, state TEXT, detail TEXT, photo BLOB)");
    }
    public void onUpgrade(SQLiteDatabase db,int from,int to){
        throw new IllegalStateException("需要数据库迁移 "+from+" → "+to);
    }
    void save(String name,String state,String detail,Bitmap photo){
        ContentValues v=new ContentValues();
        v.put("stamp",java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        v.put("product",name);v.put("state",state);v.put("detail",detail);
        if(photo!=null){
            float scale=Math.min(1,720f/Math.max(photo.getWidth(),photo.getHeight()));
            Bitmap copy=Bitmap.createScaledBitmap(photo,Math.max(1,Math.round(photo.getWidth()*scale)),Math.max(1,Math.round(photo.getHeight()*scale)),true);
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            copy.compress(Bitmap.CompressFormat.JPEG,88,buf);
            v.put("photo",buf.toByteArray());
        }
        getWritableDatabase().insertOrThrow("checks",null,v);
    }
    static final String[] STATES={"","异常","待复核","核验通过"};
    static final int PAGE_SIZE=30;
    private static final String SEARCH="(instr(lower(product||' '||stamp||' '||state),lower(?))>0 OR "+
        "(?<>'' AND instr(replace(detail,'-',''),?)>0))";
    private static String[] terms(String q){
        String date=q.matches("[0-9]{2,4}(-?[0-9]{2}){0,2}")?q.replace("-",""):"";
        return new String[]{q,date,date};
    }
    int[] counts(String q){
        int[] result=new int[STATES.length];
        try(Cursor c=getReadableDatabase().query("checks",new String[]{"state","count(*)"},SEARCH,
                terms(q),"state",null,null)){
            while(c.moveToNext()){
                result[0]+=c.getInt(1);
                for(int i=1;i<STATES.length;i++)if(STATES[i].equals(c.getString(0)))result[i]=c.getInt(1);
            }
        }
        return result;
    }
    Cursor rows(String q,int page){return rows(q,page,0);}
    Cursor rows(String q,int page,int status){
        String[] args=terms(q);
        String where=SEARCH;
        if(status>0){
            where+=" AND state=?";
            args=new String[]{args[0],args[1],args[2],STATES[status]};
        }
        return getReadableDatabase().query("checks",new String[]{"id","stamp","product","state","detail"},
                where,args,null,null,"id DESC",(page*PAGE_SIZE)+","+PAGE_SIZE);
    }
    Bitmap photo(long id){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT photo FROM checks WHERE id=?",new String[]{String.valueOf(id)})){
            if(!c.moveToFirst()||c.isNull(0))return null;
            byte[] img=c.getBlob(0);
            return android.graphics.BitmapFactory.decodeByteArray(img,0,img.length);
        }
    }
    void remove(long id){getWritableDatabase().delete("checks","id=?",new String[]{String.valueOf(id)});}
}
