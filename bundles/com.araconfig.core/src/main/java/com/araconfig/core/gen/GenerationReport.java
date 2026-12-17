package com.araconfig.core.gen;

import com.araconfig.core.Version;
import com.araconfig.core.model.Project;
import com.araconfig.core.validation.Diagnostic.Severity;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/** Self-contained HTML report of one generation run (like DaVinci's generation results). */
final class GenerationReport {

    private GenerationReport() {
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static String render(Project p, Generators.Options o, Generators.Result r, Map<String, String> fileToGenerator) {
        long warnings = r.diagnostics().stream().filter(d -> d.severity() == Severity.WARNING).count();
        int files = r.generators().stream().mapToInt(g -> g.files().size()).sum();
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>Generation report - ")
                .append(esc(p.name)).append("</title><style>")
                .append("body{font:14px/1.45 system-ui,sans-serif;margin:32px;color:#1d2330}")
                .append("h1{font-size:22px;margin:0 0 4px}h2{font-size:16px;margin:28px 0 8px}")
                .append(".meta{color:#5a6372}.cards{display:flex;gap:12px;margin:18px 0;flex-wrap:wrap}")
                .append(".card{border:1px solid #dde1e8;border-radius:8px;padding:10px 16px;min-width:110px}")
                .append(".card b{display:block;font-size:22px}table{border-collapse:collapse;width:100%}")
                .append("th,td{text-align:left;padding:6px 8px;border-bottom:1px solid #eceff3;vertical-align:top}")
                .append("th{background:#f5f7fa;font-weight:600}.ok{color:#1a7f37;font-weight:600}")
                .append("code{font-size:12px}</style></head><body>");
        sb.append("<h1>Generation report: ").append(esc(p.name)).append("</h1><div class=\"meta\">AUTOSAR ")
                .append(esc(p.autosarRelease)).append(" &middot; ").append(Version.NAME).append(' ')
                .append(Version.VERSION).append(" &middot; ")
                .append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))).append("</div>");
        sb.append("<div class=\"cards\"><div class=\"card\"><b class=\"ok\">OK</b>result</div>")
                .append("<div class=\"card\"><b>").append(r.generators().size()).append("</b>generators</div>")
                .append("<div class=\"card\"><b>").append(files).append("</b>files written</div>")
                .append("<div class=\"card\"><b>").append(r.processes().size()).append("</b>processes in scope</div>")
                .append("<div class=\"card\"><b>").append(warnings).append("</b>validation warnings</div></div>");
        sb.append("<h2>Model scope</h2><p><code>")
                .append(esc(o.scopes().isEmpty() ? Scope.ALL : String.join(", ", o.scopes())))
                .append("</code> &rarr; ").append(esc(String.join(", ", r.processes()))).append("</p>");
        sb.append("<h2>Generators</h2><table><tr><th>Generator</th><th>Description</th><th>Arguments</th>")
                .append("<th>Files</th><th>Kept user files</th></tr>");
        for (Generators.GeneratorResult g : r.generators()) {
            Generator gen = GeneratorRegistry.get(g.id());
            Map<String, String> args = o.args().getOrDefault(g.id(), Map.of());
            sb.append("<tr><td><code>").append(esc(g.id())).append("</code></td><td>").append(esc(gen.description()))
                    .append("</td><td><code>").append(esc(args.toString())).append("</code></td><td>")
                    .append(g.files().size()).append("</td><td>").append(g.skipped().size()).append("</td></tr>");
        }
        sb.append("</table><h2>Files</h2><table><tr><th>File</th><th>Generator</th></tr>");
        for (Map.Entry<String, String> e : fileToGenerator.entrySet()) {
            sb.append("<tr><td><code>").append(esc(e.getKey())).append("</code></td><td><code>")
                    .append(esc(e.getValue())).append("</code></td></tr>");
        }
        sb.append("</table><p class=\"meta\">SHA-256 of every file: generation_log.json</p></body></html>\n");
        return sb.toString();
    }
}
