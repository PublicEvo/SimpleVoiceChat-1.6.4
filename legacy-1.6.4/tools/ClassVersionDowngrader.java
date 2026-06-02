import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

public class ClassVersionDowngrader {

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            throw new IllegalArgumentException("Usage: ClassVersionDowngrader <input.jar> <output.jar> <majorVersion>");
        }

        String inputJar = args[0];
        String outputJar = args[1];
        int targetMajorVersion = Integer.parseInt(args[2]);

        downgrade(inputJar, outputJar, targetMajorVersion);
    }

    private static void downgrade(String inputJar, String outputJar, int targetMajorVersion) throws IOException {
        JarInputStream input = new JarInputStream(new FileInputStream(inputJar));
        try {
            JarOutputStream output = new JarOutputStream(new FileOutputStream(outputJar), input.getManifest());
            try {
                JarEntry entry;
                while ((entry = input.getNextJarEntry()) != null) {
                    JarEntry newEntry = new JarEntry(entry.getName());
                    output.putNextEntry(newEntry);

                    if (!entry.isDirectory()) {
                        byte[] bytes = readAllBytes(input);
                        if (entry.getName().endsWith(".class")) {
                            downgradeClassVersion(bytes, targetMajorVersion);
                        }
                        output.write(bytes);
                    }

                    output.closeEntry();
                }
            } finally {
                output.close();
            }
        } finally {
            input.close();
        }
    }

    private static void downgradeClassVersion(byte[] bytes, int targetMajorVersion) {
        if (bytes.length < 8) {
            return;
        }
        if ((bytes[0] & 255) != 0xCA || (bytes[1] & 255) != 0xFE || (bytes[2] & 255) != 0xBA || (bytes[3] & 255) != 0xBE) {
            return;
        }

        int currentMajorVersion = ((bytes[6] & 255) << 8) | (bytes[7] & 255);
        if (currentMajorVersion <= targetMajorVersion) {
            return;
        }

        bytes[6] = (byte) ((targetMajorVersion >> 8) & 255);
        bytes[7] = (byte) (targetMajorVersion & 255);
    }

    private static byte[] readAllBytes(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) >= 0) {
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

}
