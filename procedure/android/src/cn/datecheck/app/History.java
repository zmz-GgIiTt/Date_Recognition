package cn.datecheck.app;

import android.database.sqlite.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import java.io.ByteArrayOutputStream;

final class History extends SQLiteOpenHelper {
    History(Context c){super(c,"checks.db",null,1);}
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
    Cursor rows(String q,int page){
        return getReadableDatabase().query("checks",new String[]{"id","stamp","product","state","detail"},
                "instr(product||stamp||state,?)>0",new String[]{q},null,null,"id DESC",(page*30)+",31");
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
