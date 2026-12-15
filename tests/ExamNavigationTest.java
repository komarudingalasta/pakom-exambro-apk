package id.pakkom.exambro;
import static id.pakkom.exambro.ExamNavigation.*;

public class ExamNavigationTest {
    public static void main(String[] args) {
        for (String bad : new String[]{"http://a.com","javascript:alert(1)","https://u@a.com",
                "https://a.com:65536","https://a.com:0","https://a.com\\@b.net","https:///path"})
            if (validHttps(bad)) throw new AssertionError(bad);
        assert allowed(HOME, HOME+"index.html?q=1#x", false);
        assert !allowed(HOME, HOME+"%2e%2e/index.html", false);
        assert !allowed(HOME, "https://komarudingalasta.github.io/other/", false);
        assert allowed("https://a.org", "https://a.org:443/questions", true);
        assert !allowed("https://a.org", "https://a.org:444/", true);
        assert !allowed("https://a.org", "https://a.org.other.org", true);
        assert allowed("https://forms.gle/abc","https://docs.google.com/forms/d/e/x",true);
        assert !allowed("https://forms.gle/abc","https://docs.google.com/document/",true);
        System.out.println("ExamNavigation passed");
    }
}
