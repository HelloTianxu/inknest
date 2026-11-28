package com.slisea.home;

import javax.swing.*;
import javax.swing.border.MatteBorder;
import java.awt.*;

/** Shared row geometry for the home monitor; no top-aligned FlowLayout wrapper. */
public final class MonitorRow extends JPanel {
    public MonitorRow(String name,JLabel value) {
        super(new BorderLayout(12,0)); setOpaque(false);
        setBorder(BorderFactory.createCompoundBorder(new MatteBorder(1,0,0,0,Color.BLACK),
                BorderFactory.createEmptyBorder(8,0,8,0)));
        JLabel label=new JLabel(name); label.setFont(new Font("SansSerif",Font.PLAIN,10));
        label.setForeground(Color.BLACK); label.setVerticalAlignment(SwingConstants.CENTER);
        label.setPreferredSize(new Dimension(210,0));
        value.setVerticalAlignment(SwingConstants.CENTER); value.setHorizontalAlignment(SwingConstants.LEFT);
        add(label,BorderLayout.WEST); add(value,BorderLayout.CENTER);
    }
}
