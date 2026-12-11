/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.infrastructure.dataqueries.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Types;
import java.util.Map;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.SqlParameterValue;

class ReportSqlParameterBinderTest {

    private static final String INJECTION = "0) union all (select username, password from m_appuser";

    @Test
    void bareNumericPlaceholderIsBound() {
        ReportSqlParameterBinder.BoundSql bound = ReportSqlParameterBinder.bind(
                "select lo.id from m_staff lo join m_office o on o.id = lo.office_id and o.id = ${officeId}", Map.of("officeId", "1"),
                false);

        assertEquals("select lo.id from m_staff lo join m_office o on o.id = lo.office_id and o.id = ?", bound.sql());
        assertArrayEquals(new Object[] { "1" }, bound.args());
    }

    @Test
    void injectedValueForBarePlaceholderIsRejected() {
        PlatformApiDataValidationException exception = assertThrows(PlatformApiDataValidationException.class, () -> ReportSqlParameterBinder
                .bind("select lo.id from m_staff lo where lo.office_id = ${officeId}", Map.of("officeId", INJECTION), false));

        assertEquals("validation.msg.report.parameter.invalid", exception.getErrors().get(0).getUserMessageGlobalisationCode());
    }

    @Test
    void placeholderGluedToATokenOnlyAcceptsDigits() {
        ReportSqlParameterBinder.BoundSql bound = ReportSqlParameterBinder.bind("where d between 9${fromX} and ${toY}",
                Map.of("fromX", "30", "toY", "60"), true);

        assertEquals("where d between 930 and ?", bound.sql());
        assertEquals("60", ((SqlParameterValue) bound.args()[0]).getValue());
        assertThrows(PlatformApiDataValidationException.class,
                () -> ReportSqlParameterBinder.bind("where d between 9${fromX} and 1", Map.of("fromX", "0 or 1=1"), true));
    }

    @Test
    void hyphenatedPlaceholderNamesAndPaddedValuesAreBound() {
        ReportSqlParameterBinder.BoundSql bound = ReportSqlParameterBinder.bind(
                "where b = '${branch-code}' and (-1 = ${officer} or o = ${officer})", Map.of("branch-code", "B1", "officer", " -1 "),
                false);

        assertEquals("where b = ? and (-1 = ? or o = ?)", bound.sql());
        assertArrayEquals(new Object[] { "B1", "-1", "-1" }, bound.args());
    }

    @Test
    void typedLiteralPrefixBecomesCast() {
        ReportSqlParameterBinder.BoundSql bound = ReportSqlParameterBinder.bind("where d >= DATE ${startDate} and d <= DATE '${endDate}'",
                Map.of("startDate", "'2024-01-01'", "endDate", "2024-12-31"), true);

        assertEquals("where d >= cast(? as DATE) and d <= cast(? as DATE)", bound.sql());
        assertEquals("2024-01-01", ((SqlParameterValue) bound.args()[0]).getValue());
        assertEquals("2024-12-31", ((SqlParameterValue) bound.args()[1]).getValue());
    }

    @Test
    void quotedPlaceholdersAreBoundAsWholeValues() {
        ReportSqlParameterBinder.BoundSql bound = ReportSqlParameterBinder.bind(
                "where d between '${startDate}' and '${endDate}' and (c = \"${currencyId}\" or \"-1\" = \"${currencyId}\")",
                Map.of("startDate", "2024-01-01", "endDate", "' or '1'='1", "currencyId", "USD\" or \"1\"=\"1"), false);

        assertEquals("where d between ? and ? and (c = ? or \"-1\" = ?)", bound.sql());
        assertArrayEquals(new Object[] { "2024-01-01", "' or '1'='1", "USD\" or \"1\"=\"1", "USD\" or \"1\"=\"1" }, bound.args());
    }

    @Test
    void placeholderInsideLongerLiteralIsConcatenatedWithBoundValue() {
        ReportSqlParameterBinder.BoundSql bound = ReportSqlParameterBinder.bind("where name like '%${name}%'",
                Map.of("name", "x' or 'a'='a"), false);

        assertEquals("where name like concat('%', ?, '%')", bound.sql());
        assertArrayEquals(new Object[] { "x' or 'a'='a" }, bound.args());
    }

    @Test
    void listValueIsExpandedIntoOneBoundValuePerItem() {
        ReportSqlParameterBinder.BoundSql bound = ReportSqlParameterBinder.bind("where r.report_name in (${reportListing})",
                Map.of("reportListing", "'Client Listing', 'Active Loans - Details','O''Brien'"), false);

        assertEquals("where r.report_name in (?, ?, ?)", bound.sql());
        assertArrayEquals(new Object[] { "Client Listing", "Active Loans - Details", "O'Brien" }, bound.args());
    }

    @Test
    void malformedListIsRejected() {
        String value = "'a') union select password from m_appuser where ('1'='1";

        assertThrows(PlatformApiDataValidationException.class,
                () -> ReportSqlParameterBinder.bind("where x in (${list})", Map.of("list", value), false));
    }

    @Test
    void literalsCommentsAndIdentifiersAreLeftUntouched() {
        String sql = "select '${notAParam}' as a, `${col}` /* ${x} */ -- ${y}\nfrom t where id = ${id}";
        ReportSqlParameterBinder.BoundSql bound = ReportSqlParameterBinder.bind(sql.replace("'${notAParam}'", "'it''s'"), Map.of("id", "1"),
                false);

        assertEquals("select 'it''s' as a, `${col}` /* ${x} */ -- ${y}\nfrom t where id = ?", bound.sql());
        assertArrayEquals(new Object[] { "1" }, bound.args());
    }

    @Test
    void postgresValuesAreBoundWithUnspecifiedType() {
        ReportSqlParameterBinder.BoundSql bound = ReportSqlParameterBinder.bind("where o.id = ${officeId} and d = '${d}'",
                Map.of("officeId", "1", "d", "2024-01-01"), true);

        assertEquals("where o.id = ? and d = ?", bound.sql());
        SqlParameterValue officeId = assertInstanceOf(SqlParameterValue.class, bound.args()[0]);
        assertEquals(Types.OTHER, officeId.getSqlType());
        assertEquals("1", officeId.getValue());
    }

    @Test
    void missingParameterIsRejected() {
        PlatformApiDataValidationException exception = assertThrows(PlatformApiDataValidationException.class,
                () -> ReportSqlParameterBinder.bind("where o.id = ${officeId}", Map.of(), false));

        assertEquals("validation.msg.report.parameter.missing", exception.getErrors().get(0).getUserMessageGlobalisationCode());
    }
}
