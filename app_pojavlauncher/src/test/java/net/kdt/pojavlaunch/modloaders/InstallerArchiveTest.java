package net.kdt.pojavlaunch.modloaders;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import static org.junit.Assert.*;
public class InstallerArchiveTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    @Test public void acceptsExecutableArchive() throws Exception {
        File file=tmp.newFile("installer.jar");
        Manifest manifest=new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION,"1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS,"example.Main");
        try (JarOutputStream out=new JarOutputStream(new FileOutputStream(file),manifest)) {
            out.putNextEntry(new JarEntry("example/Main.class")); out.write(new byte[]{1}); out.closeEntry();
        }
        InstallerArchive.validate(file);
    }
    @Test public void rejectsTruncatedOrNonJar() throws Exception {
        File file=tmp.newFile("bad.jar");
        try (FileOutputStream out=new FileOutputStream(file)) { out.write(new byte[]{'P','K',3,4}); }
        try { InstallerArchive.validate(file); fail(); } catch (IOException expected) { }
    }
}
