import com.quantstrato.link.uid.UidParser;
public class UidParserTest {
    private static int count;
    static void expect(String s,String expected){count++;if(!java.util.Objects.equals(UidParser.parseLabeledText(s),expected))throw new AssertionError("case "+count);}
    public static void main(String[] args){
        String a="12345678901234567",b="10000000000000000";
        expect("开发者ID："+a,a);expect("头像\n开发者 ID\n"+a+"\n用户",a);expect("Developer ID: "+a,a);
        expect("华为账号 UID： "+a,a);expect("账号 UID "+a,a);expect("App ID:"+a,null);expect("accessToken :"+a,null);expect("开发者ID:"+a+"8",null);
        expect("开发者ID:"+a+"\n开发者ID:"+b,null);expect("开发者ID:"+a+"\nDeveloper ID:"+a,a);
        expect("手机号:"+a,null);expect("开发者ID",null);expect("开发者ID:"+a+"x",null);
        if(UidParser.normalizeManual(a)==null||UidParser.normalizeManual(a+"8")!=null||UidParser.normalizeManual("x"+a)!=null)throw new AssertionError("manual");
        System.out.println("PASS "+count+" labelled cases + manual validation");
    }
}
