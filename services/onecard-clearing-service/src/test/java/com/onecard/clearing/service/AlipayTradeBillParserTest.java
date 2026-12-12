package com.onecard.clearing.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AlipayTradeBillParserTest {
    private final AlipayTradeBillParser parser = new AlipayTradeBillParser();
    private static final Charset GB18030 = Charset.forName("GB18030");

    @Test
    void parsesGb18030DetailCsvAfterMetadataAndPreservesQuotedCommasAndNewlines() {
        String csv = "#支付宝交易明细查询\r\n#账号：[sandbox]\r\n"
                + "支付宝交易号,商户订单号,业务类型,商品名称,完成时间,订单金额（元）,服务费（元）,退款批次号/请求号\r\n"
                + "trade-1,merchant-1,交易,\"充值,说明\",2026-12-12 16:00:00,0.01,0.00,\r\n"
                + "trade-1,merchant-1,退款,\"退款说明\r\n第二行\",2026-12-12 16:10:00,0.01,0.00,refund-1\r\n";

        var rows = parser.parse(csv.getBytes(GB18030));

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).merchantOrderNo()).isEqualTo("merchant-1");
        assertThat(rows.get(0).businessType()).isEqualTo("交易");
        assertThat(rows.get(0).orderAmount()).hasToString("0.01");
        assertThat(rows.get(1).businessType()).isEqualTo("退款");
        assertThat(rows.get(1).refundRequestNo()).isEqualTo("refund-1");
    }

    @Test
    void extractsOnlyDetailCsvFromAlipayArchiveAndIgnoresSummaryCsv() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream archive = new ZipOutputStream(bytes, GB18030)) {
            archive.putNextEntry(new ZipEntry("业务明细.csv"));
            archive.write(detail("trade-1,merchant-1,交易,充值,2026-12-12 16:00:00,0.01,0.00,\r\n").getBytes(GB18030));
            archive.closeEntry();
            archive.putNextEntry(new ZipEntry("业务明细(汇总).csv"));
            archive.write("合计,0,0.00\r\n".getBytes(GB18030));
            archive.closeEntry();
        }

        assertThat(parser.parse(bytes.toByteArray())).hasSize(1);
    }

    @Test
    void returnsNoRowsForAnOfficialEmptyTemplateAndRejectsMissingRequiredColumns() {
        assertThat(parser.parse(detail("").getBytes(GB18030))).isEmpty();
        assertThatThrownBy(() -> parser.parse("商户订单号,业务类型\r\nmerchant-1,交易\r\n".getBytes(GB18030)))
                .isInstanceOf(com.onecard.common.exception.BizException.class);
    }

    @Test
    void rejectsUnclosedQuotedFields() {
        String csv = detail("trade-1,merchant-1,交易,\"unclosed,2026-12-12 16:00:00,0.01,0.00,\r\n");
        assertThatThrownBy(() -> parser.parse(csv.getBytes(GB18030)))
                .isInstanceOf(com.onecard.common.exception.BizException.class);
    }

    @Test
    void rejectsArchiveEntriesThatExpandBeyondTheUploadLimit() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream archive = new ZipOutputStream(bytes, GB18030)) {
            archive.putNextEntry(new ZipEntry("业务明细.csv"));
            archive.write(new byte[10 * 1024 * 1024 + 1]);
            archive.closeEntry();
        }

        assertThatThrownBy(() -> parser.parse(bytes.toByteArray()))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("expands beyond 10 MiB");
    }

    private static String detail(String rows) {
        return "#支付宝交易明细查询\r\n"
                + "支付宝交易号,商户订单号,业务类型,商品名称,完成时间,订单金额（元）,服务费（元）,退款批次号/请求号\r\n"
                + rows;
    }
}
