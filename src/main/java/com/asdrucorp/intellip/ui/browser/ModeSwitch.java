package com.asdrucorp.intellip.ui.browser;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import java.awt.FlowLayout;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * A row of icon toggle buttons, one per mode, for the editor tab's header (Text / Split / misode, Text / Split /
 * Blockbench). Picking a button reports its mode; {@link #select} only marks one.
 */
public final class ModeSwitch<M extends Enum<M>> extends JPanel {

    private final Map<M, JToggleButton> buttons;
    private final ButtonGroup group = new ButtonGroup();
    private final Consumer<M> onSelected;

    public ModeSwitch(Class<M> modes, Consumer<M> onSelected) {
        super(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        this.buttons = new EnumMap<>(modes);
        this.onSelected = onSelected;
        setOpaque(false);
        setVisible(false);
    }

    /** Adds the button of {@code mode}; buttons appear in the order added. */
    public ModeSwitch<M> add(M mode, Icon icon, String label, String tooltip) {
        JToggleButton button = new JToggleButton(icon);
        button.getAccessibleContext().setAccessibleName(label);
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        button.addActionListener(_ -> onSelected.accept(mode));
        group.add(button);
        buttons.put(mode, button);
        add(button);
        return this;
    }

    /** Marks {@code mode} as the selected one, without reporting it. */
    public void select(M mode) {
        buttons.get(mode).setSelected(true);
    }

    /** Changes the tooltip of {@code mode}'s button. */
    public void setTooltip(M mode, String tooltip) {
        buttons.get(mode).setToolTipText(tooltip);
    }
}
