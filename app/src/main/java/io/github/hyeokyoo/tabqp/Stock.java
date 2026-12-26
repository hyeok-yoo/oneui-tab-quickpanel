package io.github.hyeokyoo.tabqp;

/** Stock SystemUI class names used by more than one hook class. */
final class Stock {
    static final String SYSTEMUI = "com.android.systemui";
    /** Compose quick settings package prefix. */
    static final String QS = SYSTEMUI + ".samsung.quicksetting.";

    static final String PICKER_LARGE = SYSTEMUI + ".qs.panelresource.SecQSPanelResourceLargePicker";
    static final String POPOVER = SYSTEMUI + ".shade.PanelPopOverManager";
    static final String NSSL = SYSTEMUI + ".statusbar.notification.stack.NotificationStackScrollLayout";
    static final String ROW = SYSTEMUI + ".statusbar.notification.row.ExpandableNotificationRow";
    static final String STORE = QS + "ui.panel.PanelItemStoreImpl";
    static final String SCREEN_TYPE = QS + "ui.panel.ScreenType";

    private Stock() {}
}
