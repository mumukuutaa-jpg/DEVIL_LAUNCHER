package net.kdt.pojavlaunch.modloaders;

import java.io.File;
import java.io.IOException;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/** Reject truncated or non-executable installer downloads before handing them to the JVM. */
public final class InstallerArchive {
    private InstallerArchive() { }
    public static void validate(File file) throws IOException {
        if (file == null || !file.isFile() || !file.canRead() || file.length() == 0)
            throw new IOException("Installer archive is missing or empty");
        try (JarFile jar = new JarFile(file)) {
            Manifest manifest = jar.getManifest();
            String main = manifest == null ? null : manifest.getMainAttributes().getValue(Attributes.Name.MAIN_CLASS);
            if (main == null || main.trim().isEmpty() || jar.getJarEntry(main.trim().replace('.', '/') + ".class") == null)
                throw new IOException("Installer archive is missing its main class");
        }
    }
}
