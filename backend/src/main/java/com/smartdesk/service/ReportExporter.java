package com.smartdesk.service;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.smartdesk.service.ReportService.Report;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** PDF (OpenPDF) and Excel (Apache POI) export of a report. */
public final class ReportExporter {
    private ReportExporter() {}

    public static byte[] xlsx(Report r) throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet s = wb.createSheet("Summary");
            String[][] rows = {
                    {"Period", r.period()}, {"Generated", r.generatedAt()}, {"Total incidents", String.valueOf(r.total())},
                    {"Resolved", String.valueOf(r.resolved())}, {"Open", String.valueOf(r.open())},
                    {"SLA breached", String.valueOf(r.breached())}, {"Avg resolution (min)", String.valueOf(r.avgResolutionMin())},
                    {"SLA compliance %", String.valueOf(r.slaCompliancePct())}};
            int i = 0;
            for (String[] x : rows) {
                Row row = s.createRow(i++);
                row.createCell(0).setCellValue(x[0]);
                row.createCell(1).setCellValue(x[1]);
            }
            counts(wb.createSheet("By category"), "Category", r.byCategory());
            counts(wb.createSheet("By service"), "Service", r.byService());
            counts(wb.createSheet("By severity"), "Severity", r.bySeverity());

            Sheet e = wb.createSheet("Engineers");
            Row h = e.createRow(0);
            h.createCell(0).setCellValue("Engineer");
            h.createCell(1).setCellValue("Resolved");
            h.createCell(2).setCellValue("Avg resolution (min)");
            h.createCell(3).setCellValue("SLA met %");
            int k = 1;
            for (ReportService.EngPerf p : r.engineers()) {
                Row row = e.createRow(k++);
                row.createCell(0).setCellValue(p.name());
                row.createCell(1).setCellValue(p.resolved());
                row.createCell(2).setCellValue(p.avgResolutionMin());
                row.createCell(3).setCellValue(p.slaPct());
            }
            Sheet t = wb.createSheet("Trend");
            Row th = t.createRow(0);
            th.createCell(0).setCellValue("Bucket");
            th.createCell(1).setCellValue("Created");
            th.createCell(2).setCellValue("Resolved");
            int q = 1;
            for (ReportService.Trend p : r.trend()) {
                Row row = t.createRow(q++);
                row.createCell(0).setCellValue(p.label());
                row.createCell(1).setCellValue(p.created());
                row.createCell(2).setCellValue(p.resolved());
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static void counts(Sheet s, String head, java.util.List<ReportService.NameCount> l) {
        Row h = s.createRow(0);
        h.createCell(0).setCellValue(head);
        h.createCell(1).setCellValue("Incidents");
        int i = 1;
        for (ReportService.NameCount c : l) {
            Row row = s.createRow(i++);
            row.createCell(0).setCellValue(c.name());
            row.createCell(1).setCellValue(c.count());
        }
    }

    public static byte[] pdf(Report r) {
        try {
            return pdfBytes(r);
        } catch (Exception e) {
            throw new IllegalStateException("PDF export failed: " + e.getMessage(), e);
        }
    }

    private static byte[] pdfBytes(Report r) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 36, 36, 36, 36);
        PdfWriter.getInstance(doc, out);
        doc.open();
        Font h1 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18);
        Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12);
        doc.add(new Paragraph("SmartDesk Pro - " + r.period().toUpperCase() + " REPORT", h1));
        doc.add(new Paragraph("Generated " + r.generatedAt() + "\n\n"));
        PdfPTable sum = new PdfPTable(2);
        String[][] rows = {{"Total incidents", "" + r.total()}, {"Resolved", "" + r.resolved()}, {"Open", "" + r.open()},
                {"SLA breached", "" + r.breached()}, {"Average resolution (min)", "" + r.avgResolutionMin()},
                {"SLA compliance", r.slaCompliancePct() + " %"}};
        for (String[] x : rows) {
            sum.addCell(x[0]);
            sum.addCell(x[1]);
        }
        doc.add(sum);
        table(doc, "Category-wise incidents", h2, r.byCategory());
        table(doc, "Service-wise incidents", h2, r.byService());
        table(doc, "Severity", h2, r.bySeverity());

        doc.add(new Paragraph("\nEngineer performance", h2));
        PdfPTable e = new PdfPTable(4);
        for (String x : new String[]{"Engineer", "Resolved", "Avg min", "SLA met %"}) e.addCell(new Phrase(x, h2));
        for (ReportService.EngPerf p : r.engineers()) {
            e.addCell(p.name());
            e.addCell("" + p.resolved());
            e.addCell("" + p.avgResolutionMin());
            e.addCell("" + p.slaPct());
        }
        doc.add(e);
        doc.close();
        return out.toByteArray();
    }

    private static void table(Document doc, String title, Font h2, java.util.List<ReportService.NameCount> l) throws Exception {
        doc.add(new Paragraph("\n" + title, h2));
        PdfPTable t = new PdfPTable(2);
        t.setHorizontalAlignment(Element.ALIGN_LEFT);
        for (ReportService.NameCount c : l) {
            t.addCell(c.name());
            t.addCell("" + c.count());
        }
        doc.add(t);
    }
}
