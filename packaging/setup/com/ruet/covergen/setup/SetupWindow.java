package com.ruet.covergen.setup;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/**
 * The setup program for CSE Cover Craft.
 *
 * <p>It copies the application into a folder the user picks, and creates a desktop
 * shortcut and a Start Menu entry when the user asks for them. The whole application,
 * including the Java runtime, is copied, so the installed copy needs no Java on the
 * computer.</p>
 */
public final class SetupWindow extends JFrame {

    private static final String APP_NAME = "CSE Cover Craft";

    /** The folder the application was unpacked into, next to this program. */
    private final Path sourceFolder;

    private final JTextField locationField = new JTextField();
    private final JCheckBox desktopShortcutBox = new JCheckBox("Create a desktop shortcut", true);
    private final JCheckBox startMenuBox = new JCheckBox("Add to the Start Menu", true);
    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private final JLabel statusLabel = new JLabel(" ");

    public SetupWindow(Path sourceFolder) {
        this.sourceFolder = sourceFolder;
        setTitle(APP_NAME + " Setup");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setSize(560, 420);
        setMinimumSize(new Dimension(560, 420));
        setLocationRelativeTo(null);
        setResizable(false);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                confirmClose();
            }
        });

        JPanel content = new JPanel(new BorderLayout(0, 14));
        content.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));
        content.add(buildHeader(), BorderLayout.NORTH);
        content.add(buildBody(), BorderLayout.CENTER);
        content.add(buildFooter(), BorderLayout.SOUTH);
        setContentPane(content);

        Path defaultTarget = defaultInstallFolder();
        locationField.setText(defaultTarget.toString());
    }

    /**
     * Where the application is installed when the user does not pick a folder.
     *
     * <p>The program files folder needs extra rights, so a folder under the user's own
     * home is used instead.</p>
     */
    private Path defaultInstallFolder() {
        String appData = System.getenv("LOCALAPPDATA");
        if (appData == null || appData.isEmpty()) {
            appData = System.getProperty("user.home");
        }
        return Path.of(appData, "Programs", APP_NAME);
    }

    private JPanel buildHeader() {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);

        JLabel icon = new JLabel();
        icon.setPreferredSize(new Dimension(56, 56));
        icon.setIcon(new AppIcon());
        header.add(icon, BorderLayout.WEST);

        JPanel text = new JPanel(new BorderLayout(0, 2));
        text.setOpaque(false);
        JLabel title = new JLabel(APP_NAME + " Setup");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
        JLabel subtitle = new JLabel("Install the cover page generator on this computer.");
        subtitle.setForeground(new Color(95, 102, 112));
        text.add(title, BorderLayout.NORTH);
        text.add(subtitle, BorderLayout.SOUTH);
        header.add(text, BorderLayout.CENTER);
        return header;
    }

    private JPanel buildBody() {
        JPanel body = new JPanel(new GridBagLayout());
        body.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new java.awt.Insets(6, 0, 6, 0);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0;
        body.add(new JLabel("Install in:"), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1;
        locationField.setEditable(false);
        locationField.setCaretPosition(0);
        body.add(locationField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        JButton browse = new JButton("Browse...");
        browse.addActionListener(e -> chooseFolder());
        body.add(browse, gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 3;
        gbc.weightx = 1;
        body.add(desktopShortcutBox, gbc);

        gbc.gridy = 2;
        body.add(startMenuBox, gbc);

        gbc.gridy = 3;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weighty = 1;
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        body.add(spacer, gbc);

        gbc.gridy = 4;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        progressBar.setVisible(false);
        body.add(progressBar, gbc);

        gbc.gridy = 5;
        gbc.fill = GridBagConstraints.NONE;
        statusLabel.setForeground(new Color(95, 102, 112));
        body.add(statusLabel, gbc);
        return body;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);

        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> confirmClose());

        JButton install = new JButton("Install");
        install.addActionListener(e -> startInstall());

        JPanel buttons = new JPanel();
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(install);
        footer.add(buttons, BorderLayout.EAST);
        return footer;
    }

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setCurrentDirectory(new File(locationField.getText()));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            locationField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void confirmClose() {
        int answer = JOptionPane.showConfirmDialog(this,
                "Cancel the installation?", APP_NAME + " Setup",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.YES_OPTION) {
            dispose();
            System.exit(0);
        }
    }

    /**
     * Copies the application and creates the shortcuts the user asked for.
     */
    private void startInstall() {
        Path target = Path.of(locationField.getText().trim());
        if (target.toString().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please choose where to install the program.",
                    APP_NAME + " Setup", JOptionPane.WARNING_MESSAGE);
            return;
        }
        progressBar.setVisible(true);
        progressBar.setValue(0);
        statusLabel.setText("Installing...");

        new SwingWorker<Void, Integer>() {
            @Override
            protected void process(java.util.List<Integer> chunks) {
                if (!chunks.isEmpty()) {
                    progressBar.setValue(chunks.get(chunks.size() - 1));
                }
            }

            @Override
            protected Void doInBackground() throws Exception {
                copyTree(sourceFolder, target, percent -> publish(percent));
                if (desktopShortcutBox.isSelected()) {
                    createShortcut(desktopFolder().resolve(APP_NAME + ".lnk"), target);
                }
                if (startMenuBox.isSelected()) {
                    Path startMenu = Path.of(System.getenv("APPDATA"),
                            "Microsoft", "Windows", "Start Menu", "Programs");
                    Files.createDirectories(startMenu);
                    createShortcut(startMenu.resolve(APP_NAME + ".lnk"), target);
                }
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (Exception e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    JOptionPane.showMessageDialog(SetupWindow.this,
                            "The installation failed:\n" + cause.getMessage(),
                            APP_NAME + " Setup", JOptionPane.ERROR_MESSAGE);
                    progressBar.setVisible(false);
                    statusLabel.setText(" ");
                    return;
                }
                progressBar.setValue(100);
                statusLabel.setText("Installed in " + target);
                JOptionPane.showMessageDialog(SetupWindow.this,
                        APP_NAME + " is installed in:\n" + target,
                        APP_NAME + " Setup", JOptionPane.INFORMATION_MESSAGE);
                dispose();
                System.exit(0);
            }
        }.execute();
    }

    /**
     * The desktop folder, which is often redirected to OneDrive or to another drive.
     *
     * <p>Windows keeps the real location in the registry, so it is read from there
     * instead of being assumed to be a folder under the home directory.</p>
     */
    private Path desktopFolder() {
        try {
            Process process = new ProcessBuilder("reg", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\User Shell Folders",
                    "/v", "Desktop")
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            process.waitFor();
            for (String line : output.split("\\R")) {
                String marker = line.contains("REG_EXPAND_SZ") ? "REG_EXPAND_SZ" : "REG_SZ";
                int start = line.indexOf(marker);
                if (start < 0) {
                    continue;
                }
                String value = line.substring(start + marker.length()).trim();
                if (value.isEmpty()) {
                    continue;
                }
                return Path.of(expandEnvironment(value));
            }
        } catch (Exception ignored) {
            // Fall through to the plain home folder below.
        }
        return Path.of(System.getProperty("user.home"), "Desktop");
    }

    /** Replaces the %USERPROFILE% style parts of a registry path with their values. */
    private static String expandEnvironment(String value) {
        return value.replace("%USERPROFILE%", System.getProperty("user.home"))
                .replace("%HOMEDRIVE%", System.getenv("HOMEDRIVE") == null ? "C:" : System.getenv("HOMEDRIVE"))
                .replace("%HOMEPATH%", System.getenv("HOMEPATH") == null ? "" : System.getenv("HOMEPATH"));
    }

    /**
     * Copies the application into the target folder.
     *
     * <p>The setup program itself is left behind: only the application is installed, so
     * the installed folder holds nothing but the program the user will actually use.</p>
     */
    private static void copyTree(Path source, Path target, java.util.function.IntConsumer onProgress)
            throws IOException {
        final List<Path> files = new ArrayList<>();
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                String name = file.getFileName().toString();
                boolean isSetupFile = name.startsWith("Install CSE Cover Craft")
                        || name.startsWith("CSE_Cover_Craft_Setup");
                if (!isSetupFile) {
                    files.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        int done = 0;
        for (Path file : files) {
            Path destination = target.resolve(source.relativize(file).toString());
            Files.createDirectories(destination.getParent());
            Files.copy(file, destination, StandardCopyOption.REPLACE_EXISTING);
            done++;
            if (onProgress != null) {
                onProgress.accept(Math.min((int) (done * 100L / files.size()), 99));
            }
        }
    }

    /**
     * Writes a shortcut that starts the installed application.
     *
     * <p>The paths are handed to PowerShell through environment variables, because a
     * folder name may hold an apostrophe, and that would break a quoted command line.</p>
     */
    private void createShortcut(Path linkPath, Path installFolder) throws Exception {
        Path exe = installFolder.resolve(APP_NAME + ".exe");
        Path icon = installFolder.resolve("app").resolve("app_icon.ico");

        ProcessBuilder builder = new ProcessBuilder("powershell", "-NoProfile",
                "-ExecutionPolicy", "Bypass", "-Command", shortcutScript());
        builder.environment().put("SHORTCUT_PATH", linkPath.toString());
        builder.environment().put("SHORTCUT_TARGET", exe.toString());
        builder.environment().put("SHORTCUT_WORKDIR", installFolder.toString());
        builder.environment().put("SHORTCUT_ICON", icon + ",0");
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        if (process.waitFor() != 0) {
            throw new IOException("The shortcut could not be created: " + output);
        }
    }

    /** The PowerShell that writes the shortcut, reading the paths from the environment. */
    private static String shortcutScript() {
        return "$sh = New-Object -ComObject WScript.Shell;"
                + "$l = $sh.CreateShortcut($env:SHORTCUT_PATH);"
                + "$l.TargetPath = $env:SHORTCUT_TARGET;"
                + "$l.WorkingDirectory = $env:SHORTCUT_WORKDIR;"
                + "$l.IconLocation = $env:SHORTCUT_ICON;"
                + "$l.Description = 'CSE Cover Craft (Word and PDF)';"
                + "$l.Save()";
    }

    /**
     * The crest of the university, drawn as the icon of the setup window.
     */
    private static final class AppIcon implements javax.swing.Icon {
        @Override
        public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(22, 138, 96));
            g2.fillRoundRect(x, y, 56, 56, 12, 12);
            g2.setColor(Color.WHITE);
            g2.setFont(new Font("Times New Roman", Font.BOLD, 26));
            String text = "CSE";
            int width = g2.getFontMetrics().stringWidth(text);
            g2.drawString(text, x + (56 - width) / 2, y + 36);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 56;
        }

        @Override
        public int getIconHeight() {
            return 56;
        }
    }

    /**
     * Finds the application folder that is being installed.
     *
     * <p>The setup program and the application sit next to each other in the release
     * folder, so the application is looked for beside the setup program itself. The
     * folder the program was started from is used as a fallback.</p>
     */
    private static Path findSourceFolder(String[] args) {
        if (args.length > 0) {
            Path given = Path.of(args[0]);
            if (Files.isDirectory(given)) {
                return given;
            }
        }
        Path start = Path.of("").toAbsolutePath();
        Path candidate = start.resolve("CSE Cover Craft");
        if (Files.isDirectory(candidate)) {
            return candidate;
        }
        return start;
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // The default look and feel is good enough.
        }
        Path source = findSourceFolder(args);
        SwingUtilities.invokeLater(() -> {
            SetupWindow window = new SetupWindow(source);
            window.setVisible(true);
        });
    }
}
