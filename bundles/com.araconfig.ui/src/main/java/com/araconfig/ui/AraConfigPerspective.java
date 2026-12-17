package com.araconfig.ui;

import org.eclipse.ui.IFolderLayout;
import org.eclipse.ui.IPageLayout;
import org.eclipse.ui.IPerspectiveFactory;

/** Project explorer left, model editors in the middle, validation below. */
public class AraConfigPerspective implements IPerspectiveFactory {

    public static final String ID = "com.araconfig.ui.perspective";

    @Override
    public void createInitialLayout(IPageLayout layout) {
        String editors = layout.getEditorArea();
        layout.setEditorAreaVisible(true);
        IFolderLayout left = layout.createFolder("araconfig.left", IPageLayout.LEFT, 0.2f, editors);
        left.addView(IPageLayout.ID_PROJECT_EXPLORER);
        IFolderLayout bottom = layout.createFolder("araconfig.bottom", IPageLayout.BOTTOM, 0.7f, editors);
        bottom.addView(ValidationView.ID);
        layout.addShowViewShortcut(ValidationView.ID);
        layout.addShowViewShortcut(IPageLayout.ID_PROJECT_EXPLORER);
    }
}
