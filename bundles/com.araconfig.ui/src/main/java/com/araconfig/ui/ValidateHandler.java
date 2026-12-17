package com.araconfig.ui;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;

/** F8: validate the project in the active editor and show the result. */
public class ValidateHandler extends AbstractHandler {

    @Override
    public Object execute(ExecutionEvent event) {
        ArxmlEditor editor = Editors.active(event);
        if (editor != null) {
            ValidationView.validateAndShow(editor);
        }
        return null;
    }
}
