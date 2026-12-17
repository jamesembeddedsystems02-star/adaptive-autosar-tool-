package com.araconfig.ui;

import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.handlers.HandlerUtil;

/** Finds the active AraConfig editor for a command, or tells the user to open one. */
final class Editors {

    private Editors() {
    }

    static ArxmlEditor active(ExecutionEvent event) {
        IEditorPart part = HandlerUtil.getActiveEditor(event);
        if (part instanceof ArxmlEditor) {
            return (ArxmlEditor) part;
        }
        MessageDialog.openInformation(HandlerUtil.getActiveShell(event), "AraConfig",
                "Open an AraConfig project (.arxml) in the model editor first, "
                        + "or create one with AraConfig > New Sample Project.");
        return null;
    }
}
