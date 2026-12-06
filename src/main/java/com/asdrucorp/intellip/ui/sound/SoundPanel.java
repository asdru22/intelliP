package com.asdrucorp.intellip.ui.sound;

import com.asdrucorp.intellip.presenter.SoundView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.sound.Waveform;
import com.asdrucorp.intellip.ui.KeyBindings;
import com.asdrucorp.intellip.ui.editor.EditorTheme;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.JSlider;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Locale;

/**
 * The sound player tab ({@link SoundView}): a tool bar (play/pause, stop, loop, time, volume) above the waveform, which
 * seeks where it is clicked or dragged, and what the file holds below it. Space plays and pauses.
 */
public final class SoundPanel extends JPanel implements SoundView {

    private static final String LOADING = "loading";
    private static final String MESSAGE = "message";
    private static final String SOUND = "sound";

    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final JLabel message = new JLabel("", SwingConstants.CENTER);
    private final WaveformPanel waveform = new WaveformPanel();
    private final JPanel details = new JPanel(new GridBagLayout());
    private final JButton play = toolButton(new JButton(), "Play (Space)");
    private final JButton stop = toolButton(new JButton(SoundIcons.stop()), "Stop");
    private final JToggleButton loop = toolButton(new JToggleButton(SoundIcons.loop()), "Loop");
    private final JLabel time = new JLabel();
    private final JSlider volume = new JSlider(0, 100, 100);
    private Listener listener = new Listener() {
        @Override
        public void onPlayPause() {
        }

        @Override
        public void onStop() {
        }

        @Override
        public void onSeek(double fraction) {
        }

        @Override
        public void onVolumeChanged(int percent) {
        }

        @Override
        public void onLoopChanged(boolean loop) {
        }
    };
    /** The sound's length in seconds, 0 before it is read. */
    private double length;
    private double position;
    /** Set while the view itself moves a control, so it is not reported back. */
    private boolean updating;

    public SoundPanel() {
        super(new BorderLayout());
        add(toolBar(), BorderLayout.NORTH);

        JLabel loading = new JLabel("Reading sound…", SwingConstants.CENTER);
        loading.setForeground(UIManager.getColor("Label.disabledForeground"));
        content.add(loading, LOADING);
        message.setForeground(UIManager.getColor("Label.disabledForeground"));
        content.add(message, MESSAGE);
        JPanel sound = new JPanel(new BorderLayout(0, 12));
        sound.setOpaque(false);
        sound.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        sound.add(waveform, BorderLayout.CENTER);
        details.setOpaque(false);
        sound.add(details, BorderLayout.SOUTH);
        content.add(sound, SOUND);
        add(content, BorderLayout.CENTER);

        play.addActionListener(_ -> listener.onPlayPause());
        stop.addActionListener(_ -> listener.onStop());
        loop.addActionListener(_ -> listener.onLoopChanged(loop.isSelected()));
        volume.addChangeListener(_ -> {
            if (!updating) {
                listener.onVolumeChanged(volume.getValue());
            }
        });
        KeyBindings.bind(this, WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, KeyAction.PLAY_PAUSE, () -> {
            if (play.isEnabled()) {
                listener.onPlayPause();
            }
        });
        showPlaying(false);
        setPlayable(false, null);
        showLoading();
    }

    private JComponent toolBar() {
        JPanel bar = new JPanel();
        bar.setLayout(new BoxLayout(bar, BoxLayout.X_AXIS));
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(2, 4, 2, 8)));
        bar.add(play);
        bar.add(stop);
        bar.add(loop);
        JSeparator separator = new JSeparator(SwingConstants.VERTICAL);
        separator.setMaximumSize(new Dimension(8, 20));
        bar.add(Box.createHorizontalStrut(4));
        bar.add(separator);
        time.setFont(EditorTheme.editorFont().deriveFont(Font.PLAIN, time.getFont().getSize2D()));
        bar.add(time);
        bar.add(Box.createHorizontalGlue());
        JLabel speaker = new JLabel(SoundIcons.volume());
        speaker.setToolTipText("Volume");
        bar.add(speaker);
        bar.add(Box.createHorizontalStrut(4));
        volume.setFocusable(false);
        volume.setToolTipText("Volume");
        Dimension size = new Dimension(110, volume.getPreferredSize().height);
        volume.setPreferredSize(size);
        volume.setMaximumSize(size);
        bar.add(volume);
        return bar;
    }

    private static <B extends AbstractButton> B toolButton(B button, String tooltip) {
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.setFocusable(false);
        button.setToolTipText(tooltip);
        return button;
    }

    @Override
    public boolean requestFocusInWindow() {
        return waveform.requestFocusInWindow();
    }

    /** The tab closed: drops the waveform. */
    public void dispose() {
        waveform.setWaveform(Waveform.EMPTY);
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void showLoading() {
        cards.show(content, LOADING);
    }

    @Override
    public void showError(String text) {
        message.setText(text);
        cards.show(content, MESSAGE);
        length = 0;
        updateTime();
    }

    @Override
    public void showSound(Details sound, Waveform outline) {
        length = sound.seconds();
        waveform.setWaveform(outline);
        showDetails(sound);
        cards.show(content, SOUND);
        updateTime();
    }

    private void showDetails(Details sound) {
        details.removeAll();
        String channels = switch (sound.channels()) {
            case 1 -> "mono";
            case 2 -> "stereo";
            default -> sound.channels() + " channels";
        };
        row("Format", "Ogg Vorbis, " + String.format(Locale.ROOT, "%,d Hz", sound.sampleRate()) + ", " + channels);
        if (sound.channels() > 1) {
            row("", "Minecraft plays only mono sounds from where they are; this one is heard everywhere at once.")
                    .setForeground(UIManager.getColor("Label.disabledForeground"));
        }
        row("Length", format(sound.seconds()));
        row("Size", size(sound.bytes()));
        if (!sound.vendor().isEmpty()) {
            row("Vendor", sound.vendor());
        }
        for (String comment : sound.comments()) {
            int equals = comment.indexOf('=');
            String name = equals < 0 ? "" : comment.substring(0, equals);
            String value = equals < 0 ? comment : comment.substring(equals + 1);
            row(name.isEmpty() ? "Comment" : capitalize(name), value);
        }
        details.revalidate();
        details.repaint();
    }

    /** Adds a row to the details; returns its value label. */
    private JLabel row(String name, String value) {
        GridBagConstraints at = new GridBagConstraints();
        at.gridy = details.getComponentCount() / 2;
        at.anchor = GridBagConstraints.WEST;
        at.insets = new Insets(1, 0, 1, 12);
        JLabel label = new JLabel(name);
        label.setForeground(UIManager.getColor("Label.disabledForeground"));
        details.add(label, at);
        at.gridx = 1;
        at.weightx = 1;
        at.insets = new Insets(1, 0, 1, 0);
        JLabel text = new JLabel(value);
        details.add(text, at);
        return text;
    }

    @Override
    public void setPlayable(boolean playable, String reason) {
        play.setEnabled(playable);
        stop.setEnabled(playable);
        play.setToolTipText(playable || reason == null
                ? KeyBindings.withShortcut("Play / pause", KeyAction.PLAY_PAUSE) : reason);
        waveform.setCursor(Cursor.getPredefinedCursor(playable ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
        waveform.seekable = playable;
    }

    @Override
    public void showPosition(double seconds) {
        position = seconds;
        waveform.setPlayhead(length <= 0 ? 0 : seconds / length);
        updateTime();
    }

    @Override
    public void showPlaying(boolean playing) {
        play.setIcon(playing ? SoundIcons.pause() : SoundIcons.play());
    }

    @Override
    public void showLooping(boolean looping) {
        loop.setSelected(looping);
    }

    @Override
    public void showVolume(int percent) {
        updating = true;
        try {
            volume.setValue(percent);
        } finally {
            updating = false;
        }
    }

    @Override
    public void applyTheme(Theme theme) {
        Color background = EditorTheme.background(theme);
        content.setBackground(background);
        waveform.setBackground(background);
        waveform.light = theme == Theme.INTELLIJ;
        waveform.repaint();
    }

    private void updateTime() {
        time.setText(" " + format(position) + " / " + format(length));
    }

    /** {@code m:ss.cc}. */
    static String format(double seconds) {
        long hundredths = Math.round(Math.max(0, seconds) * 100);
        return String.format(Locale.ROOT, "%d:%02d.%02d", hundredths / 6000, hundredths / 100 % 60, hundredths % 100);
    }

    private static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kilobytes = bytes / 1024.0;
        return kilobytes < 1024 ? String.format(Locale.ROOT, "%.1f KB", kilobytes)
                : String.format(Locale.ROOT, "%.1f MB", kilobytes / 1024);
    }

    private static String capitalize(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    /** The waveform: played part in the accent color, the rest grey, a line at the playhead. Clicks seek. */
    private final class WaveformPanel extends JComponent {
        private Waveform outline = Waveform.EMPTY;
        private double playhead;
        boolean seekable;
        boolean light;

        WaveformPanel() {
            setFocusable(true);
            setOpaque(true);
            setPreferredSize(new Dimension(400, 160));
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    seek(e);
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    seek(e);
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void seek(MouseEvent e) {
            if (seekable && getWidth() > 0) {
                listener.onSeek(Math.clamp((double) e.getX() / getWidth(), 0, 1));
            }
        }

        void setWaveform(Waveform outline) {
            this.outline = outline;
            playhead = 0;
            repaint();
        }

        void setPlayhead(double fraction) {
            playhead = Math.clamp(fraction, 0, 1);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            int width = getWidth();
            int height = getHeight();
            g.setColor(getBackground());
            g.fillRect(0, 0, width, height);
            int middle = height / 2;
            Color accent = UIManager.getColor("Component.accentColor");
            Color played = accent != null ? accent : new Color(0x4A88C7);
            Color unplayed = light ? new Color(0xA0A0A0) : new Color(0x6E6E6E);
            g.setColor(unplayed);
            g.drawLine(0, middle, width, middle);
            int slices = outline.slices();
            int head = (int) Math.round(playhead * width);
            if (slices > 0) {
                float[] min = outline.min();
                float[] max = outline.max();
                double half = (height - 2) / 2.0;
                for (int x = 0; x < width; x++) {
                    int from = (int) ((long) x * slices / width);
                    int to = Math.max(from + 1, (int) ((long) (x + 1) * slices / width));
                    float low = 0;
                    float high = 0;
                    for (int slice = from; slice < Math.min(to, slices); slice++) {
                        low = Math.min(low, min[slice]);
                        high = Math.max(high, max[slice]);
                    }
                    int top = middle - (int) Math.round(high * half);
                    int bottom = middle - (int) Math.round(low * half);
                    g.setColor(x < head ? played : unplayed);
                    g.drawLine(x, top, x, Math.max(top, bottom));
                }
            }
            if (seekable) {
                g.setColor(UIManager.getColor("Label.foreground"));
                int x = Math.min(head, width - 1);
                g.drawLine(x, 0, x, height);
            }
        }
    }
}
