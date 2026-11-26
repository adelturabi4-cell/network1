package peerconnect.client;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.plaf.ColorUIResource;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.text.JTextComponent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;

final class ClientTheme {
    static final Color BACKGROUND = new Color(0x10191b);
    static final Color PANEL = new Color(0x172325);
    static final Color WELL = new Color(0x111c1e);
    static final Color FIELD = new Color(0x1d2d2f);
    static final Color LINE = new Color(0x324247);
    static final Color TEXT = new Color(0xedf6ef);
    static final Color MUTED = new Color(0xa2b9b3);
    static final Color MINT = new Color(0x99f5cf);
    static final Color BRASS = new Color(0xffcc8d);
    static final Color ERROR = new Color(0xffafaa);

    private ClientTheme() { }

    static void install() {
        UIManager.put("Label.font", font(13, Font.PLAIN));
        UIManager.put("Button.font", font(13, Font.BOLD));
        UIManager.put("ComboBox.font", font(13, Font.PLAIN));
        UIManager.put("ToolTip.background", FIELD);
        UIManager.put("ToolTip.foreground", TEXT);
        UIManager.put("ToolTip.border", BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(LINE), BorderFactory.createEmptyBorder(5, 8, 5, 8)));
        UIManager.put("ComboBox.disabledForeground", new ColorUIResource(MUTED));
    }

    static Font font(int size, int style) {
        return new Font("Segoe UI", style, size);
    }

    static Font mono(int size) {
        return new Font("Monospaced", Font.PLAIN, size);
    }

    static JLabel label(String text, int size, int weight, Color color) {
        JLabel label = new JLabel(text);
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setFont(font(size, weight));
        label.setForeground(color);
        return label;
    }

    static JPanel panel(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }

    static JPanel surface(LayoutManager layout, Color color, int radius) {
        JPanel panel = new JPanel(layout) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = smooth(graphics);
                g.setColor(color);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius);
                g.setColor(LINE);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
                g.dispose();
            }
        };
        panel.setOpaque(false);
        return panel;
    }

    static JButton button(String text, boolean primary) {
        JButton button = new JButton(text) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = smooth(graphics);
                Color fill = primary ? MINT : FIELD;
                if (!isEnabled()) {
                    fill = new Color(0x233435);
                } else if (getModel().isPressed()) {
                    fill = primary ? new Color(0x7bd9b5) : new Color(0x30494a);
                } else if (getModel().isRollover()) {
                    fill = primary ? new Color(0xc1ffe3) : new Color(0x2a3d3e);
                }
                g.setColor(fill);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g.setColor(isFocusOwner() ? BRASS : primary && isEnabled() ? fill : LINE);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
                g.setFont(getFont());
                g.setColor(!isEnabled() ? MUTED : primary ? BACKGROUND : TEXT);
                var metrics = g.getFontMetrics();
                g.drawString(getText(), (getWidth() - metrics.stringWidth(getText())) / 2,
                        (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
                g.dispose();
            }
        };
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setBorder(BorderFactory.createEmptyBorder(8, 11, 8, 11));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setRolloverEnabled(true);
        return button;
    }

    static void field(JTextComponent field) {
        field.setFont(font(13, Font.PLAIN));
        field.setForeground(TEXT);
        field.setBackground(FIELD);
        field.setCaretColor(MINT);
        field.setDisabledTextColor(MUTED);
        field.setSelectionColor(new Color(0x36625a));
        field.setSelectedTextColor(TEXT);
        field.setBorder(focusBorder(7, 9));
    }

    static AbstractBorder focusBorder(int vertical, int horizontal) {
        return new AbstractBorder() {
            @Override
            public Insets getBorderInsets(Component component, Insets insets) {
                insets.set(vertical, horizontal, vertical, horizontal);
                return insets;
            }

            @Override
            public void paintBorder(Component component, Graphics graphics, int x, int y, int width, int height) {
                graphics.setColor(component.isFocusOwner() ? MINT : LINE);
                graphics.drawRect(x, y, width - 1, height - 1);
            }
        };
    }

    static void combo(JComboBox<?> combo) {
        combo.setBackground(FIELD);
        combo.setForeground(TEXT);
        combo.setBorder(focusBorder(4, 7));
        combo.setUI(new BasicComboBoxUI() {
            @Override
            protected JButton createArrowButton() {
                JButton arrow = new JButton() {
                    @Override
                    protected void paintComponent(Graphics graphics) {
                        Graphics2D g = smooth(graphics);
                        int x = getWidth() / 2;
                        int y = getHeight() / 2;
                        g.setColor(MUTED);
                        g.drawLine(x - 4, y - 2, x, y + 2);
                        g.drawLine(x, y + 2, x + 4, y - 2);
                        g.dispose();
                    }
                };
                arrow.setPreferredSize(new Dimension(22, 20));
                arrow.setBorderPainted(false);
                arrow.setContentAreaFilled(false);
                return arrow;
            }
        });
        combo.setRenderer((list, value, index, selected, focus) -> {
            JLabel label = label(value == null ? "" : value.toString(), 13, Font.PLAIN, TEXT);
            label.setOpaque(true);
            label.setBackground(selected && index >= 0 ? new Color(0x31504a) : FIELD);
            label.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
            return label;
        });
    }

    static JScrollPane scroll(Component content, Color background) {
        JScrollPane scroll = new JScrollPane(content);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(background);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(9, 0));
        scroll.getVerticalScrollBar().setUI(new BasicScrollBarUI() {
            @Override
            protected void paintTrack(Graphics g, JComponent c, Rectangle bounds) {
                g.setColor(background);
                g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }

            @Override
            protected void paintThumb(Graphics g, JComponent c, Rectangle bounds) {
                g.setColor(LINE);
                g.fillRoundRect(bounds.x + 2, bounds.y + 2, bounds.width - 4, bounds.height - 4, 5, 5);
            }

            @Override
            protected JButton createDecreaseButton(int orientation) {
                return emptyButton();
            }

            @Override
            protected JButton createIncreaseButton(int orientation) {
                return emptyButton();
            }

            private JButton emptyButton() {
                JButton button = new JButton();
                button.setPreferredSize(new Dimension(0, 0));
                return button;
            }
        });
        return scroll;
    }

    static Graphics2D smooth(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }
}
