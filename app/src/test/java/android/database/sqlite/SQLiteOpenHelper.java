package android.database.sqlite;
import android.content.Context;
/** Test stand-in: one in-memory SQLite database per helper. */
public abstract class SQLiteOpenHelper implements AutoCloseable {
  private final int version; private SQLiteDatabase db; private boolean opening;
  public SQLiteOpenHelper(Context c, String name, SQLiteDatabase.CursorFactory f, int version){ this.version = version; }
  public synchronized SQLiteDatabase getWritableDatabase(){
    if (db == null) { db = new SQLiteDatabase(); onConfigure(db); onCreate(db); onOpen(db); }
    return db; }
  public SQLiteDatabase getReadableDatabase(){ return getWritableDatabase(); }
  public void onConfigure(SQLiteDatabase d){} public void onOpen(SQLiteDatabase d){}
  public abstract void onCreate(SQLiteDatabase d);
  public abstract void onUpgrade(SQLiteDatabase d, int o, int n);
  public void onDowngrade(SQLiteDatabase d, int o, int n){}
  public void close(){} public String getDatabaseName(){return "mem";}
  public void setWriteAheadLoggingEnabled(boolean b){}
}
