package android.database.sqlite;
import android.content.ContentValues; import android.database.Cursor;
import java.lang.reflect.*; import java.sql.*; import java.util.*;
/** Test stand-in for Android's SQLite, on the real SQLite engine (sqlite-jdbc, in memory). */
public final class SQLiteDatabase implements AutoCloseable {
  public interface CursorFactory {}
  public static final int CONFLICT_NONE=0, CONFLICT_ROLLBACK=1, CONFLICT_ABORT=2, CONFLICT_FAIL=3, CONFLICT_IGNORE=4, CONFLICT_REPLACE=5;
  private final Connection c;
  SQLiteDatabase(){ try { Class.forName("org.sqlite.JDBC"); c = DriverManager.getConnection("jdbc:sqlite::memory:"); } catch(Exception e){ throw new RuntimeException(e);} }
  private PreparedStatement ps(String sql, Object[] a) throws SQLException {
    PreparedStatement p = c.prepareStatement(sql);
    if (a != null) for (int i=0;i<a.length;i++) { if (a[i] instanceof byte[]) p.setBytes(i+1,(byte[])a[i]); else p.setObject(i+1,a[i]); }
    return p; }
  public synchronized void execSQL(String s){ execSQL(s, null); }
  public synchronized void execSQL(String s, Object[] a){ try(PreparedStatement p=ps(s,a)){ p.execute(); } catch(SQLException e){ throw new RuntimeException(s, e);} }
  public synchronized long insert(String t, String n, ContentValues v){ return insertWithOnConflict(t,n,v,0); }
  public long insertOrThrow(String t, String n, ContentValues v){ return insert(t,n,v); }
  public synchronized long insertWithOnConflict(String t, String n, ContentValues v, int conflict){
    String or = conflict==5?" OR REPLACE":conflict==4?" OR IGNORE":"";
    String sql="INSERT"+or+" INTO "+t+" ("+String.join(",",v.m.keySet())+") VALUES ("+String.join(",",Collections.nCopies(v.m.size(),"?"))+")";
    try(PreparedStatement p=ps(sql,v.m.values().toArray())){ p.executeUpdate(); try(Statement s=c.createStatement(); ResultSet r=s.executeQuery("select last_insert_rowid()")){ r.next(); return r.getLong(1);} }
    catch(SQLException e){ return -1; } }
  public synchronized int delete(String t, String w, String[] a){ try(PreparedStatement p=ps("DELETE FROM "+t+(w==null?"":" WHERE "+w),a)){ return p.executeUpdate(); } catch(SQLException e){ throw new RuntimeException(e);} }
  public synchronized int update(String t, ContentValues v, String w, String[] a){
    List<Object> all=new ArrayList<>(v.m.values()); if(a!=null) all.addAll(Arrays.asList(a));
    try(PreparedStatement p=ps("UPDATE "+t+" SET "+String.join(",",v.m.keySet().stream().map(k->k+"=?").toList())+(w==null?"":" WHERE "+w),all.toArray())){ return p.executeUpdate(); } catch(SQLException e){ throw new RuntimeException(e);} }
  private final Deque<Boolean> open = new ArrayDeque<>(); private boolean undo;
  /** Like Android: transactions nest, and one that isn't marked successful undoes the outermost. */
  public synchronized void beginTransaction(){ if (open.isEmpty()) { undo = false; auto(false); } open.push(false); }
  public synchronized void setTransactionSuccessful(){ open.pop(); open.push(true); }
  public synchronized void endTransaction(){ if (!open.pop()) undo = true; if (open.isEmpty()) { try { if (undo) c.rollback(); else c.commit(); } catch(SQLException e){ throw new RuntimeException(e);} auto(true); } }
  private void auto(boolean on){ try { c.setAutoCommit(on); } catch(SQLException e){ throw new RuntimeException(e);} }
  public void close(){}
  public boolean isOpen(){return true;}
  public synchronized Cursor rawQuery(String s, String[] a){
    // Android binds every argument as text; SQLite's column affinity does the rest. LIMIT needs a number.
    Object[] b = a==null?null:Arrays.stream(a).map(x-> x!=null && x.matches("-?\\d{1,18}") ? (Object)Long.valueOf(x) : x).toArray();
    try(PreparedStatement p=ps(s,b); ResultSet r=p.executeQuery()){
      int n=r.getMetaData().getColumnCount(); List<Object[]> rows=new ArrayList<>(); List<String> names=new ArrayList<>();
      for(int i=1;i<=n;i++) names.add(r.getMetaData().getColumnLabel(i));
      while(r.next()){ Object[] o=new Object[n]; for(int i=0;i<n;i++) o[i]=r.getObject(i+1); rows.add(o);} 
      return cursor(rows,names);
    } catch(SQLException e){ throw new RuntimeException(s,e);} }
  private static Cursor cursor(List<Object[]> rows, List<String> names){
    int[] at={-1};
    return (Cursor)Proxy.newProxyInstance(SQLiteDatabase.class.getClassLoader(), new Class[]{Cursor.class}, (p,m,x)->{
      switch(m.getName()){
        case "moveToNext": return ++at[0] < rows.size();
        case "moveToFirst": at[0]=0; return !rows.isEmpty();
        case "getCount": return rows.size();
        case "close": return null;
        case "getColumnIndex": case "getColumnIndexOrThrow": return names.indexOf(x[0]);
        case "isNull": return rows.get(at[0])[(int)x[0]]==null;
        case "getLong": { Object v=rows.get(at[0])[(int)x[0]]; return v==null?0L: v instanceof Number ? ((Number)v).longValue() : Long.parseLong(v.toString()); }
        case "getInt": { Object v=rows.get(at[0])[(int)x[0]]; return v==null?0: v instanceof Number ? ((Number)v).intValue() : Integer.parseInt(v.toString()); }
        case "getDouble": { Object v=rows.get(at[0])[(int)x[0]]; return v==null?0d: ((Number)v).doubleValue(); }
        case "getFloat": { Object v=rows.get(at[0])[(int)x[0]]; return v==null?0f: ((Number)v).floatValue(); }
        case "getString": { Object v=rows.get(at[0])[(int)x[0]]; return v==null?null:v.toString(); }
        case "getBlob": return rows.get(at[0])[(int)x[0]];
        case "hashCode": return 1; case "equals": return p==x[0]; case "toString": return "cursor";
        default: throw new UnsupportedOperationException("Cursor."+m.getName());
      }});
  }
}
