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
package org.apache.fineract.infrastructure.dataqueries.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.util.List;
import org.apache.fineract.infrastructure.dataqueries.service.ReadReportingService;
import org.apache.fineract.infrastructure.report.provider.ReportingProcessServiceProvider;
import org.apache.fineract.infrastructure.report.service.ReportingProcessService;
import org.apache.fineract.infrastructure.security.exception.NoAuthorizationException;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.useradministration.domain.AppUser;
import org.glassfish.jersey.internal.util.collection.MultivaluedStringMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RunreportsApiResourceTest {

    private static final String PARAMETER = "loanOfficerIdSelectAll";

    private final PlatformSecurityContext context = mock(PlatformSecurityContext.class);
    private final ReadReportingService readReportingService = mock(ReadReportingService.class);
    private final AppUser user = mock(AppUser.class);
    private RunreportsApiResource resource;

    @BeforeEach
    void setUp() {
        when(context.authenticatedUser()).thenReturn(user);
        when(user.hasNotPermissionForReport(anyString())).thenReturn(true);
        when(user.hasNotPermissionForAnyOf("ALL_FUNCTIONS", "ALL_FUNCTIONS_READ", "REPORTING_SUPER_USER")).thenReturn(true);
        when(readReportingService.getReportType(anyString(), anyBoolean(), anyBoolean())).thenReturn("Table");

        ReportingProcessService processService = mock(ReportingProcessService.class);
        when(processService.processRequest(anyString(), any())).thenReturn(Response.ok().build());
        ReportingProcessServiceProvider provider = mock(ReportingProcessServiceProvider.class);
        when(provider.findReportingProcessService("Table")).thenReturn(processService);

        resource = new RunreportsApiResource(context, readReportingService, provider);
    }

    @Test
    void parameterLookupRequiresPermissionForALinkedReport() {
        when(readReportingService.retrieveReportNamesUsingParameter(PARAMETER, false)).thenReturn(List.of("Active Loans - Details"));

        assertThrows(NoAuthorizationException.class, () -> resource.runReport(PARAMETER, parameterLookup(), false));
    }

    @Test
    void parameterLookupIsAllowedWithPermissionForALinkedReport() {
        when(readReportingService.retrieveReportNamesUsingParameter(PARAMETER, false)).thenReturn(List.of("Active Loans - Details"));
        when(user.hasNotPermissionForReport("Active Loans - Details")).thenReturn(false);

        assertEquals(200, resource.runReport(PARAMETER, parameterLookup(), false).getStatus());
    }

    @Test
    void reportingSuperUserCanLookUpAnyParameter() {
        when(user.hasNotPermissionForAnyOf("ALL_FUNCTIONS", "ALL_FUNCTIONS_READ", "REPORTING_SUPER_USER")).thenReturn(false);

        assertEquals(200, resource.runReport(PARAMETER, parameterLookup(), false).getStatus());
    }

    @Test
    void staffCanRunSpecialParameterListings() {
        when(readReportingService.isSpecialParameter("reportCategoryList")).thenReturn(true);

        assertEquals(200, resource.runReport("reportCategoryList", parameterLookup(), false).getStatus());
    }

    @Test
    void selfServiceUsersCanRunSpecialParameterListings() {
        when(readReportingService.isSpecialParameter("FullReportList")).thenReturn(true);

        assertEquals(200, resource.runReport("FullReportList", parameterLookup(), true).getStatus());
    }

    @Test
    void selfServiceParameterLookupIsDeniedWhenNotAttachedToASelfServiceReport() {
        when(user.hasNotPermissionForAnyOf("ALL_FUNCTIONS", "ALL_FUNCTIONS_READ", "REPORTING_SUPER_USER")).thenReturn(false);
        when(readReportingService.retrieveReportNamesUsingParameter(PARAMETER, false)).thenReturn(List.of("Active Loans - Details"));
        when(user.hasNotPermissionForReport("Active Loans - Details")).thenReturn(false);
        when(readReportingService.retrieveReportNamesUsingParameter(PARAMETER, true)).thenReturn(List.of());

        assertThrows(NoAuthorizationException.class, () -> resource.runReport(PARAMETER, parameterLookup(), true));
    }

    @Test
    void selfServiceParameterLookupIsAllowedForAPermittedSelfServiceReport() {
        when(readReportingService.retrieveReportNamesUsingParameter(eq(PARAMETER), eq(true))).thenReturn(List.of("Self Service Loans"));
        when(user.hasNotPermissionForReport("Self Service Loans")).thenReturn(false);

        assertEquals(200, resource.runReport(PARAMETER, parameterLookup(), true).getStatus());
    }

    @Test
    void reportWithoutPermissionIsDenied() {
        UriInfo uriInfo = mock(UriInfo.class);
        when(uriInfo.getQueryParameters()).thenReturn(new MultivaluedStringMap());

        assertThrows(NoAuthorizationException.class, () -> resource.runReport("Active Loans - Details", uriInfo, false));
    }

    private static UriInfo parameterLookup() {
        MultivaluedMap<String, String> queryParams = new MultivaluedStringMap();
        queryParams.putSingle("parameterType", "true");
        queryParams.putSingle("R_officeId", "1");
        UriInfo uriInfo = mock(UriInfo.class);
        when(uriInfo.getQueryParameters()).thenReturn(queryParams);
        return uriInfo;
    }
}
