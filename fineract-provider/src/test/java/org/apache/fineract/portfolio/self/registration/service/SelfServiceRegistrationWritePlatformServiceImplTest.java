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
package org.apache.fineract.portfolio.self.registration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.campaigns.sms.data.SmsProviderData;
import org.apache.fineract.infrastructure.campaigns.sms.service.SmsCampaignDropdownReadPlatformService;
import org.apache.fineract.infrastructure.core.domain.EmailDetail;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.GmailBackedPlatformEmailService;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.sms.domain.SmsMessage;
import org.apache.fineract.infrastructure.sms.domain.SmsMessageRepository;
import org.apache.fineract.infrastructure.sms.scheduler.SmsMessageScheduledJobService;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.client.domain.ClientRepositoryWrapper;
import org.apache.fineract.portfolio.client.exception.ClientNotFoundException;
import org.apache.fineract.portfolio.self.registration.domain.SelfServiceRegistration;
import org.apache.fineract.portfolio.self.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.portfolio.self.registration.exception.SelfServiceRegistrationNotFoundException;
import org.apache.fineract.useradministration.domain.AppUser;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicy;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicyRepository;
import org.apache.fineract.useradministration.domain.Role;
import org.apache.fineract.useradministration.domain.RoleRepository;
import org.apache.fineract.useradministration.domain.UserDomainService;
import org.apache.fineract.useradministration.service.AppUserReadPlatformService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SelfServiceRegistrationWritePlatformServiceImplTest {

    private static final String ACCOUNT_NUMBER = "000000001";
    private static final String STORED_EMAIL = "client@example.com";

    @Mock
    private SelfServiceRegistrationRepository selfServiceRegistrationRepository;
    @Mock
    private SelfServiceRegistrationReadPlatformService selfServiceRegistrationReadPlatformService;
    @Mock
    private ClientRepositoryWrapper clientRepository;
    @Mock
    private PasswordValidationPolicyRepository passwordValidationPolicyRepository;
    @Mock
    private UserDomainService userDomainService;
    @Mock
    private GmailBackedPlatformEmailService gmailBackedPlatformEmailService;
    @Mock
    private SmsMessageRepository smsMessageRepository;
    @Mock
    private SmsMessageScheduledJobService smsMessageScheduledJobService;
    @Mock
    private SmsCampaignDropdownReadPlatformService smsCampaignDropdownReadPlatformService;
    @Mock
    private AppUserReadPlatformService appUserReadPlatformService;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private Client client;

    private SelfServiceRegistrationWritePlatformServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new SelfServiceRegistrationWritePlatformServiceImpl(selfServiceRegistrationRepository, new FromJsonHelper(),
                selfServiceRegistrationReadPlatformService, clientRepository, passwordValidationPolicyRepository, userDomainService,
                gmailBackedPlatformEmailService, smsMessageRepository, smsMessageScheduledJobService,
                smsCampaignDropdownReadPlatformService, appUserReadPlatformService, roleRepository);
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    private void givenRegistrationForExistingClient() {
        PasswordValidationPolicy policy = mock(PasswordValidationPolicy.class);
        when(policy.getRegex()).thenReturn(".*");
        when(passwordValidationPolicyRepository.findActivePasswordValidationPolicy()).thenReturn(policy);
        when(appUserReadPlatformService.isUsernameExist(anyString())).thenReturn(false);
        when(selfServiceRegistrationReadPlatformService.isClientExist(anyString(), anyString(), anyString(), any(), anyBoolean()))
                .thenReturn(true);
        when(clientRepository.getClientByAccountNumber(ACCOUNT_NUMBER)).thenReturn(client);
    }

    private static String emailRegistrationRequest(String email) {
        return "{\"accountNumber\":\"" + ACCOUNT_NUMBER + "\",\"firstName\":\"Jane\",\"lastName\":\"Doe\",\"username\":\"jdoe\","
                + "\"password\":\"Password123!\",\"authenticationMode\":\"email\",\"email\":\"" + email + "\"}";
    }

    @Test
    void createRegistrationRequestRejectsEmailNotStoredOnClient() {
        givenRegistrationForExistingClient();
        when(client.emailAddress()).thenReturn(STORED_EMAIL);

        assertThrows(ClientNotFoundException.class,
                () -> service.createRegistrationRequest(emailRegistrationRequest("attacker@example.com")));

        verify(selfServiceRegistrationRepository, never()).saveAndFlush(any());
        verifyNoInteractions(gmailBackedPlatformEmailService);
    }

    @Test
    void createRegistrationRequestRejectsClientWithoutStoredEmail() {
        givenRegistrationForExistingClient();
        when(client.emailAddress()).thenReturn(null);

        assertThrows(ClientNotFoundException.class,
                () -> service.createRegistrationRequest(emailRegistrationRequest("attacker@example.com")));

        verify(selfServiceRegistrationRepository, never()).saveAndFlush(any());
        verifyNoInteractions(gmailBackedPlatformEmailService);
    }

    @Test
    void createRegistrationRequestSendsTokenToStoredEmail() {
        givenRegistrationForExistingClient();
        when(client.emailAddress()).thenReturn(STORED_EMAIL);

        SelfServiceRegistration registration = service.createRegistrationRequest(emailRegistrationRequest("Client@Example.com"));

        assertEquals(STORED_EMAIL, registration.getEmail());
        verify(selfServiceRegistrationRepository).saveAndFlush(registration);
        ArgumentCaptor<EmailDetail> emailCaptor = ArgumentCaptor.forClass(EmailDetail.class);
        verify(gmailBackedPlatformEmailService).sendDefinedEmail(emailCaptor.capture());
        assertEquals(STORED_EMAIL, emailCaptor.getValue().getAddress());
    }

    @Test
    void createUserRejectsPendingRequestWithEmailNotStoredOnClient() {
        SelfServiceRegistration registration = SelfServiceRegistration.instance(client, ACCOUNT_NUMBER, "Jane", "Doe", null,
                "attacker@example.com", "1234", "jdoe", "Password123!");
        when(selfServiceRegistrationRepository.getRequestByIdAndAuthenticationToken(1L, "1234")).thenReturn(registration);
        when(client.emailAddress()).thenReturn(STORED_EMAIL);

        assertThrows(SelfServiceRegistrationNotFoundException.class,
                () -> service.createUser("{\"requestId\":1,\"authenticationToken\":\"1234\"}"));

        verifyNoInteractions(userDomainService);
    }

    @Test
    void createRegistrationRequestAcceptsStoredEmailWithSurroundingSpaces() {
        givenRegistrationForExistingClient();
        when(client.emailAddress()).thenReturn(" " + STORED_EMAIL + " ");

        SelfServiceRegistration registration = service.createRegistrationRequest(emailRegistrationRequest(STORED_EMAIL));

        assertEquals(STORED_EMAIL, registration.getEmail());
    }

    @Test
    void createUserRejectsPendingRequestWithEmailDifferingOnlyInCase() {
        SelfServiceRegistration registration = SelfServiceRegistration.instance(client, ACCOUNT_NUMBER, "Jane", "Doe", null,
                "Client@example.com", "1234", "jdoe", "Password123!");
        when(selfServiceRegistrationRepository.getRequestByIdAndAuthenticationToken(1L, "1234")).thenReturn(registration);
        when(client.emailAddress()).thenReturn(STORED_EMAIL);

        assertThrows(SelfServiceRegistrationNotFoundException.class,
                () -> service.createUser("{\"requestId\":1,\"authenticationToken\":\"1234\"}"));

        verifyNoInteractions(userDomainService);
    }

    @Test
    void createRegistrationRequestSendsSmsToStoredMobileNumber() {
        givenRegistrationForExistingClient();
        ThreadLocalContextUtil
                .setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.now(ZoneId.systemDefault()))));
        when(client.mobileNo()).thenReturn("5555550199");
        when(smsCampaignDropdownReadPlatformService.retrieveSmsProviders())
                .thenReturn(List.of(new SmsProviderData(1L, null, null, null, null, null)));

        SelfServiceRegistration registration = service.createRegistrationRequest("{\"accountNumber\":\"" + ACCOUNT_NUMBER
                + "\",\"firstName\":\"Jane\",\"lastName\":\"Doe\",\"username\":\"jdoe\",\"password\":\"Password123!\","
                + "\"authenticationMode\":\"mobile\",\"email\":\"attacker@example.com\",\"mobileNumber\":\"5555550100\"}");

        assertEquals("5555550199", registration.getMobileNumber());
        ArgumentCaptor<SmsMessage> smsCaptor = ArgumentCaptor.forClass(SmsMessage.class);
        verify(smsMessageRepository).save(smsCaptor.capture());
        assertEquals("5555550199", smsCaptor.getValue().getMobileNo());
        verify(smsMessageScheduledJobService).sendTriggeredMessage(eq(List.of(smsCaptor.getValue())), eq(1L));
        verifyNoInteractions(gmailBackedPlatformEmailService);
    }

    @Test
    void createUserCreatesSelfServiceUserForPendingRequestWithStoredEmail() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "Africa/Kampala", null));
        SelfServiceRegistration registration = SelfServiceRegistration.instance(client, ACCOUNT_NUMBER, "Jane", "Doe", null, STORED_EMAIL,
                "1234", "jdoe", "Password123!");
        when(selfServiceRegistrationRepository.getRequestByIdAndAuthenticationToken(1L, "1234")).thenReturn(registration);
        when(client.emailAddress()).thenReturn(STORED_EMAIL);
        when(client.getId()).thenReturn(1L);
        when(client.getFirstname()).thenReturn("Jane");
        when(client.getLastname()).thenReturn("Doe");
        when(roleRepository.getRoleByName(anyString())).thenReturn(mock(Role.class));

        AppUser appUser = service.createUser("{\"requestId\":1,\"authenticationToken\":\"1234\"}");

        assertEquals(STORED_EMAIL, appUser.getEmail());
        verify(userDomainService).create(appUser, true);
    }
}
