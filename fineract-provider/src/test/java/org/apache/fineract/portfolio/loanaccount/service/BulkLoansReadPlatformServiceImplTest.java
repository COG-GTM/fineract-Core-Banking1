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
package org.apache.fineract.portfolio.loanaccount.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.organisation.staff.data.StaffAccountSummaryCollectionData;
import org.apache.fineract.organisation.staff.data.StaffAccountSummaryCollectionData.LoanAccountSummary;
import org.apache.fineract.portfolio.accountdetails.data.LoanAccountSummaryData;
import org.apache.fineract.portfolio.accountdetails.service.AccountDetailsReadPlatformService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

@ExtendWith(MockitoExtension.class)
class BulkLoansReadPlatformServiceImplTest {

    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private PlatformSecurityContext context;
    @Mock
    private AccountDetailsReadPlatformService accountDetailsReadPlatformService;

    @InjectMocks
    private BulkLoansReadPlatformServiceImpl service;

    @Test
    @SuppressWarnings("unchecked")
    void loanOfficerSummaryLoadsLoansOncePerOwnerKindAndKeepsOwnerOrder() {
        final LoanAccountSummary client9 = new LoanAccountSummary(9L, "c9");
        final LoanAccountSummary client4 = new LoanAccountSummary(4L, "c4");
        final LoanAccountSummary group2 = new LoanAccountSummary(2L, "g2");
        when(jdbcTemplate.query(contains("from m_client"), any(RowMapper.class), eq(7L), any())).thenReturn(List.of(client9, client4));
        when(jdbcTemplate.query(contains("from m_group"), any(RowMapper.class), eq(7L), any())).thenReturn(List.of(group2));
        final LoanAccountSummaryData loanA = mock(LoanAccountSummaryData.class);
        final LoanAccountSummaryData loanB = mock(LoanAccountSummaryData.class);
        final LoanAccountSummaryData loanC = mock(LoanAccountSummaryData.class);
        when(accountDetailsReadPlatformService.retrieveClientLoanAccountsByLoanOfficerId(List.of(9L, 4L), 7L))
                .thenReturn(Map.of(9L, List.of(loanA, loanB)));
        when(accountDetailsReadPlatformService.retrieveGroupLoanAccountsByLoanOfficerId(List.of(2L), 7L))
                .thenReturn(Map.of(2L, List.of(loanC)));

        final StaffAccountSummaryCollectionData result = service.retrieveLoanOfficerAccountSummary(7L);

        assertSame(StaffAccountSummaryCollectionData.class, result.getClass());
        assertEquals(List.of(loanA, loanB), client9.getLoans());
        assertEquals(List.of(), client4.getLoans());
        assertEquals(List.of(loanC), group2.getLoans());
        verify(accountDetailsReadPlatformService).retrieveClientLoanAccountsByLoanOfficerId(List.of(9L, 4L), 7L);
        verify(accountDetailsReadPlatformService).retrieveGroupLoanAccountsByLoanOfficerId(List.of(2L), 7L);
        verifyNoMoreInteractions(accountDetailsReadPlatformService);
    }
}
