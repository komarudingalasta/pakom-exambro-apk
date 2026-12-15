package id.pakkom.exambro;
public class SessionPinTest {
    public static void main(String[] args) throws Exception {
        String pin = "06709182";
        String record = SessionPin.create(pin);
        assert SessionPin.usable(record);
        assert !SessionPin.usable(null);
        assert !SessionPin.usable(record.substring(1));
        assert !SessionPin.usable(record.replace("v1:", "v2:"));
        assert !SessionPin.valid("1234");
        assert !SessionPin.valid("1234567890123");
        assert !SessionPin.valid("1234abcd");
        assert !record.equals(SessionPin.create(pin));
        assert SessionPin.matches(pin,record);
        assert !SessionPin.matches("06709183",record);
        assert !SessionPin.matches(pin,null);
        assert SessionPin.cooldown(4)==1000;
        assert SessionPin.cooldown(5)==60000;
        System.out.println("SessionPin passed");
    }
}
