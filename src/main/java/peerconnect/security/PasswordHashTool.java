package peerconnect.security;

public final class PasswordHashTool {
    private PasswordHashTool() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 0) {
            throw new IllegalArgumentException("Run without arguments; the password is read securely from the console.");
        }
        java.io.Console console = System.console();
        if (console == null) {
            throw new IllegalStateException("A terminal console is required to read the password securely.");
        }
        char[] password = console.readPassword("Password to hash: ");
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Password cannot be empty.");
        }
        try {
            System.out.println(PasswordHasher.hash(password));
        } finally {
            java.util.Arrays.fill(password, '\0');
        }
    }
}
