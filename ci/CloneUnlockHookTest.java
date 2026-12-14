package io.github.isxlan0.miappxspace;

import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

/** Verifies the Xiaoyun/cebian CLONE unlock metadata decision semantics. */
public final class CloneUnlockHookTest {
    static int original(int value) { return value + 1; }

    static final class Chain implements XposedInterface.Chain {
        final Object[] args;
        int calls;

        Chain(Object... args) { this.args = args; }

        public Executable getExecutable() {
            try { return CloneUnlockHookTest.class.getDeclaredMethod("original", int.class); }
            catch (NoSuchMethodException e) { throw new AssertionError(e); }
        }

        public Object getThisObject() { return null; }
        public List<Object> getArgs() { return Arrays.asList(args); }
        public Object getArg(int index) { return args[index]; }

        public Object proceed() throws Throwable { return proceed(args); }

        public Object proceed(Object[] supplied) throws Throwable {
            calls++;
            return supplied.length == 1 && supplied[0] instanceof Integer
                    ? ((Integer) supplied[0]) + 1 : "proceeded";
        }

        public Object proceedWith(Object receiver) throws Throwable { return proceed(); }
        public Object proceedWith(Object receiver, Object[] supplied) throws Throwable { return proceed(supplied); }
    }

    static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    public static void main(String[] args) throws Throwable {
        Chain owner = new Chain(0);
        check(Hooks.intercept(owner, CloneUnlockHook.shouldUnlockCallback()).equals(1)
                && owner.calls == 1, "owner profile unlock decision must be unchanged");
        Chain stock = new Chain(999);
        check(Hooks.intercept(stock, CloneUnlockHook.shouldUnlockCallback()).equals(Boolean.FALSE)
                && stock.calls == 0, "CLONE profile must short circuit unlock guard");
        Chain edge = new Chain(10);
        check(Hooks.intercept(edge, CloneUnlockHook.shouldUnlockCallback()).equals(Boolean.FALSE)
                && edge.calls == 0, "CLONE id lower bound must short circuit");

        Chain password = new Chain("lockscreen.password_type", 0L, 997);
        check(Hooks.intercept(password, CloneUnlockHook.lockMetadataCallback()).equals(0L)
                && password.calls == 0, "CLONE password type must read as none");
        Chain pattern = new Chain("lockscreen.pattern_ever_chosen", 0L, 996);
        check(Hooks.intercept(pattern, CloneUnlockHook.lockMetadataCallback()).equals(0L)
                && pattern.calls == 0, "CLONE pattern flag must read as none");
        Chain ownerMetadata = new Chain("lockscreen.password_type", 0L, 0);
        check(Hooks.intercept(ownerMetadata, CloneUnlockHook.lockMetadataCallback()).equals("proceeded")
                && ownerMetadata.calls == 1, "owner lock metadata must be unchanged");
        Chain otherKey = new Chain("other.key", 0L, 997);
        check(Hooks.intercept(otherKey, CloneUnlockHook.lockMetadataCallback()).equals("proceeded")
                && otherKey.calls == 1, "unrelated lock metadata keys must be untouched");

        System.out.println("PASS: CLONE unlock guard and lock metadata decisions");
    }
}
