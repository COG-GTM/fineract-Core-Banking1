/**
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
package org.apache.fineract.portfolio.accountdetails.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.infrastructure.security.utils.ColumnValidator;
import org.apache.fineract.portfolio.accountdetails.data.LoanAccountSummaryData;
import org.apache.fineract.portfolio.client.exception.ClientNotFoundException;
import org.apache.fineract.portfolio.group.exception.GroupNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

@ExtendWith(MockitoExtension.class)
class AccountDetailsReadPlatformServiceJpaRepositoryImplTest {

    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private PlatformSecurityContext context;
    @Mock
    private ColumnValidator columnValidator;

    @InjectMocks
    private AccountDetailsReadPlatformServiceJpaRepositoryImpl service;

    @Test
    void clientBatchFailsOnFirstClientOutsideHierarchyWithoutLoadingLoans() {
        when(context.officeHierarchy()).thenReturn(".2.");
        when(jdbcTemplate.queryForList(anyString(), eq(Long.class), any(Object[].class))).thenReturn(List.of(5L, 9L));

        final ClientNotFoundException e = assertThrows(ClientNotFoundException.class,
                () -> service.retrieveClientLoanAccountsByLoanOfficerId(List.of(5L, 7L, 8L, 9L), 1L));

        assertTrue(e.getDefaultUserMessage().contains("7"), e.getDefaultUserMessage());
        verify(jdbcTemplate, never()).query(anyString(), any(RowCallbackHandler.class), any(Object[].class));
    }

    @Test
    void groupBatchFailsOnFirstGroupOutsideHierarchyWithoutLoadingLoans() {
        when(context.officeHierarchy()).thenReturn(".2.");
        when(jdbcTemplate.queryForList(anyString(), eq(Long.class), any(Object[].class))).thenReturn(List.of(3L));

        final GroupNotFoundException e = assertThrows(GroupNotFoundException.class,
                () -> service.retrieveGroupLoanAccountsByLoanOfficerId(List.of(3L, 4L), 1L));

        assertTrue(e.getDefaultUserMessage().contains("4"), e.getDefaultUserMessage());
        verify(jdbcTemplate, never()).query(anyString(), any(RowCallbackHandler.class), any(Object[].class));
    }

    @Test
    void emptyBatchRunsNoQueries() {
        assertEquals(0, service.retrieveClientLoanAccountsByLoanOfficerId(List.of(), 1L).size());
        assertEquals(0, service.retrieveGroupLoanAccountsByLoanOfficerId(List.of(), 1L).size());
        verifyNoInteractions(jdbcTemplate, context);
    }

    @Test
    void clientBatchGroupsLoansByOwnerColumnInRowOrder() throws Exception {
        when(context.officeHierarchy()).thenReturn(".");
        when(jdbcTemplate.queryForList(anyString(), eq(Long.class), any(Object[].class))).thenReturn(List.of(5L, 7L, 9L));
        final ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("ownerId")).thenReturn(9L, 5L, 9L);
        when(rs.findColumn("id")).thenReturn(1);
        when(rs.getLong(1)).thenReturn(100L, 200L, 300L);
        doAnswer(invocation -> {
            final RowCallbackHandler handler = invocation.getArgument(1);
            for (int i = 0; i < 3; i++) {
                handler.processRow(rs);
            }
            return null;
        }).when(jdbcTemplate).query(contains("l.client_id as ownerId"), any(RowCallbackHandler.class), eq(5L), eq(7L), eq(9L), eq(1L));

        final Map<Long, List<LoanAccountSummaryData>> loans = service.retrieveClientLoanAccountsByLoanOfficerId(List.of(5L, 7L, 9L), 1L);

        assertEquals(List.of(9L, 5L), List.copyOf(loans.keySet()));
        assertEquals(List.of(100L, 300L), loans.get(9L).stream().map(LoanAccountSummaryData::getId).toList());
        assertEquals(List.of(200L), loans.get(5L).stream().map(LoanAccountSummaryData::getId).toList());
    }
}
