package com.araconfig.core.gen;

import com.araconfig.core.Version;
import com.araconfig.core.model.Model.Element;
import com.araconfig.core.model.Project;
import com.araconfig.core.validation.Diagnostic;
import com.araconfig.core.validation.Diagnostic.Domain;
import com.araconfig.core.validation.Diagnostic.Severity;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Self-contained HTML validation report (no external resources). */
public final class HtmlReport {

    private HtmlReport() {
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    public static String render(Project p, List<Diagnostic> diags) {
        long err = diags.stream().filter(d -> d.severity() == Severity.ERROR).count();
        long warn = diags.stream().filter(d -> d.severity() == Severity.WARNING).count();
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>Validation report - ")
                .append(esc(p.name)).append("</title><style>")
                .append("body{font:14px/1.45 system-ui,sans-serif;margin:32px;color:#1d2330}")
                .append("h1{font-size:22px;margin:0 0 4px}h2{font-size:16px;margin:28px 0 8px}")
                .append(".meta{color:#5a6372}.cards{display:flex;gap:12px;margin:18px 0}")
                .append(".card{border:1px solid #dde1e8;border-radius:8px;padding:10px 16px;min-width:110px}")
                .append(".card b{display:block;font-size:22px}table{border-collapse:collapse;width:100%}")
                .append("th,td{text-align:left;padding:6px 8px;border-bottom:1px solid #eceff3;vertical-align:top}")
                .append("th{background:#f5f7fa;font-weight:600}.ERROR{color:#b42318;font-weight:600}")
                .append(".WARNING{color:#a15c00;font-weight:600}.INFO{color:#3b5bdb}code{font-size:12px}")
                .append("</style></head><body>");
        sb.append("<h1>Validation report: ").append(esc(p.name)).append("</h1><div class=\"meta\">AUTOSAR ")
                .append(esc(p.autosarRelease)).append(" &middot; ").append(Version.NAME).append(' ')
                .append(Version.VERSION).append(" &middot; ").append(LocalDate.now()).append("</div>");
        sb.append("<div class=\"cards\"><div class=\"card\"><b class=\"ERROR\">").append(err)
                .append("</b>errors</div><div class=\"card\"><b class=\"WARNING\">").append(warn)
                .append("</b>warnings</div>");
        int elements = 0;
        for (Map.Entry<String, List<? extends Element>> c : p.categories().entrySet()) {
            elements += c.getValue().size();
        }
        sb.append("<div class=\"card\"><b>").append(elements).append("</b>model elements</div></div>");
        for (Domain d : Domain.values()) {
            List<Diagnostic> ds = diags.stream().filter(x -> x.domain() == d).toList();
            sb.append("<h2>").append(esc(d.label)).append(" (").append(ds.size()).append(")</h2>");
            if (ds.isEmpty()) {
                sb.append("<p class=\"meta\">No findings.</p>");
                continue;
            }
            sb.append("<table><tr><th>Severity</th><th>Rule</th><th>Element</th><th>Finding</th><th>Solving action</th></tr>");
            for (Diagnostic x : ds) {
                sb.append("<tr><td class=\"").append(x.severity()).append("\">").append(x.severity())
                        .append("</td><td><code>").append(x.ruleId()).append("</code></td><td><code>")
                        .append(esc(x.element())).append("</code></td><td>").append(esc(x.message()))
                        .append("</td><td>").append(x.fix() == null ? "" : esc(x.fix().description()))
                        .append("</td></tr>");
            }
            sb.append("</table>");
        }
        sb.append("</body></html>\n");
        return sb.toString();
    }
}
