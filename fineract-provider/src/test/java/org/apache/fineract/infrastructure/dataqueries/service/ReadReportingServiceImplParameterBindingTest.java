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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.config.FineractProperties;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.service.database.DatabaseSpecificSQLGenerator;
import org.apache.fineract.infrastructure.core.service.database.DatabaseTypeResolver;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.infrastructure.security.service.SqlInjectionPreventerService;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.useradministration.domain.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.rowset.SqlRowSet;

class ReadReportingServiceImplParameterBindingTest {

    private static final String PARAMETER_SQL = "select lo.id, lo.display_name from m_office o join m_staff lo on lo.office_id = o.id"
            + " where o.hierarchy like '${currentUserHierarchy}%' and o.id = ${officeId}";

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final GenericDataService genericDataService = mock(GenericDataService.class);
    private ReadReportingServiceImpl service;

    @BeforeEach
    void setUp() {
        when(genericDataService.replace(anyString(), anyString(), anyString()))
                .thenAnswer(inv -> StringUtils.replace(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2)));
        when(genericDataService.wrapSQL(anyString())).thenAnswer(inv -> "select x.* from (" + inv.getArgument(0) + ") x");

        SqlRowSet rowSet = mock(SqlRowSet.class);
        when(rowSet.next()).thenReturn(true);
        when(rowSet.getString("the_sql")).thenReturn(PARAMETER_SQL);
        when(jdbcTemplate.queryForRowSet(anyString(), eq("loanOfficerIdSelectAll"))).thenReturn(rowSet);

        Office office = mock(Office.class);
        when(office.getHierarchy()).thenReturn(".");
        AppUser user = mock(AppUser.class);
        when(user.getOffice()).thenReturn(office);
        when(user.getId()).thenReturn(7L);
        PlatformSecurityContext context = mock(PlatformSecurityContext.class);
        when(context.authenticatedUser()).thenReturn(user);

        SqlInjectionPreventerService preventer = mock(SqlInjectionPreventerService.class);
        when(preventer.quoteIdentifier(anyString())).thenAnswer(inv -> inv.getArgument(0));
        DatabaseSpecificSQLGenerator sqlGenerator = mock(DatabaseSpecificSQLGenerator.class);
        when(sqlGenerator.currentBusinessDate()).thenReturn("DATE '2024-01-01'");
        when(sqlGenerator.currentTenantDateTime()).thenReturn("TIMESTAMP '2024-01-01 00:00:00'");

        service = new ReadReportingServiceImpl(jdbcTemplate, context, genericDataService, preventer, sqlGenerator,
                mock(FineractProperties.class), mock(DatabaseTypeResolver.class));
    }

    @Test
    void injectedReportParameterIsRejectedBeforeAnySqlRuns() {
        String payload = "0) union all (select username, password from m_appuser";

        assertThrows(PlatformApiDataValidationException.class,
                () -> service.retrieveGenericResultset("loanOfficerIdSelectAll", "parameter", Map.of("${officeId}", payload), false));

        verify(genericDataService, never()).fillGenericResultSet(anyString(), any(Object[].class));
    }

    @Test
    void reportParametersAreBoundAndCannotOverrideServerValues() {
        service.retrieveGenericResultset("loanOfficerIdSelectAll", "parameter",
                Map.of("${officeId}", "1", "${currentUserHierarchy}", "%' or '1'='1"), false);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(genericDataService).fillGenericResultSet(sql.capture(), args.capture());

        assertEquals("select x.* from (select lo.id, lo.display_name from m_office o join m_staff lo on lo.office_id = o.id"
                + " where o.hierarchy like '.%' and o.id = ?) x", sql.getValue());
        assertArrayEquals(new Object[] { "1" }, args.getValue());
    }
}
