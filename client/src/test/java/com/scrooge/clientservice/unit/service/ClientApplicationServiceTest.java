package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.entity.VerificationStatus;
import com.scrooge.clientservice.fault.ForbiddenException;
import com.scrooge.clientservice.fault.NotFoundException;
import com.scrooge.clientservice.fault.ValidationException;
import com.scrooge.clientservice.repository.ClientRepository;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.ClientApplicationService;
import com.scrooge.clientservice.service.ClientCommand;
import com.scrooge.clientservice.service.LogService;
import com.scrooge.clientservice.service.OwnershipGuard;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientApplicationServiceTest {

    @Mock
    private ClientRepository clientRepository;

    @Mock
    private LogService logService;

    private ClientApplicationService service;

    @BeforeEach
    void setUp() {
        service = new ClientApplicationService(clientRepository, new OwnershipGuard(), logService);
    }

    @Test
    @SuppressWarnings("null")
    void createClientSetsAgentFromJwtSubjectForAgentRole() {
        RequestActor actor = agentActor();
        ClientCommand request = validCreateCommand();
        stubSaveAndAssignId(42L);

        Long id = service.createClient(request, actor);
        assertEquals(42L, id);

        ArgumentCaptor<ClientEntity> captor = ArgumentCaptor.forClass(ClientEntity.class);
        verify(clientRepository).saveAndFlush(captor.capture());
        ClientEntity saved = captor.getValue();
        assertEquals("agent-123", saved.getAgentId());
        assertEquals(VerificationStatus.PENDING, saved.getVerificationStatus());
    }

    @Test
    @SuppressWarnings("null")
    void createClientNormalizesFieldsBeforePersist() {
        RequestActor actor = agentActor();
        ClientCommand request = validCreateCommand();
        request.setFirstName("  Jane  ");
        request.setLastName("  Doe  ");
        request.setEmail("  JANE.DOE@EXAMPLE.COM ");
        request.setPhone("+65 9123 4567");
        request.setGender("female");
        request.setCountry("  SG ");
        request.setPostalCode(" 123456 ");
        stubSaveAndAssignId(7L);

        service.createClient(request, actor);

        ArgumentCaptor<ClientEntity> captor = ArgumentCaptor.forClass(ClientEntity.class);
        verify(clientRepository).saveAndFlush(captor.capture());
        ClientEntity saved = captor.getValue();
        assertEquals("Jane", saved.getFirstName());
        assertEquals("Doe", saved.getLastName());
        assertEquals("jane.doe@example.com", saved.getEmail());
        assertEquals("6591234567", saved.getPhone());
        assertEquals("Female", saved.getGender());
        assertEquals("SG", saved.getCountry());
        assertEquals("123456", saved.getPostalCode());
    }

    @Test
    void createClientAcceptsPhoneBoundaryAtMinTenDigits() {
        ClientCommand request = validCreateCommand();
        request.setPhone("6591234567");
        stubSaveAndAssignId(1L);

        Long id = service.createClient(request, agentActor());
        assertEquals(1L, id);
    }

    @Test
    void createClientAcceptsPhoneBoundaryAtMaxFifteenDigits() {
        ClientCommand request = validCreateCommand();
        request.setCountry("US");
        request.setPhone("112345678901234");
        request.setPostalCode("12345");
        stubSaveAndAssignId(2L);

        Long id = service.createClient(request, agentActor());
        assertEquals(2L, id);
    }

    @Test
    void createClientRejectsPhoneBelowMinimumLength() {
        ClientCommand request = validCreateCommand();
        request.setPhone("123456789");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsPhoneAboveMaximumLength() {
        ClientCommand request = validCreateCommand();
        request.setPhone("1234567890123456");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientAcceptsNameBoundaries() {
        ClientCommand request = validCreateCommand();
        request.setFirstName("Jo");
        request.setLastName("A".repeat(50));
        stubSaveAndAssignId(3L);

        Long id = service.createClient(request, agentActor());
        assertEquals(3L, id);
    }

    @Test
    void createClientRejectsFirstNameTooShort() {
        ClientCommand request = validCreateCommand();
        request.setFirstName("J");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsLastNameTooLong() {
        ClientCommand request = validCreateCommand();
        request.setLastName("A".repeat(51));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientAcceptsAgeBoundaries18And100() {
        ClientCommand age18 = validCreateCommand();
        age18.setDateOfBirth(LocalDate.now().minusYears(18));
        stubSaveAndAssignId(4L);
        Assertions.assertDoesNotThrow(() -> service.createClient(age18, agentActor()));

        ClientCommand age100 = validCreateCommand();
        age100.setDateOfBirth(LocalDate.now().minusYears(100));
        stubSaveAndAssignId(5L);
        Assertions.assertDoesNotThrow(() -> service.createClient(age100, agentActor()));
    }

    @Test
    void createClientRejectsAgeBelow18() {
        ClientCommand request = validCreateCommand();
        request.setDateOfBirth(LocalDate.now().minusYears(17));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsAgeAbove100() {
        ClientCommand request = validCreateCommand();
        request.setDateOfBirth(LocalDate.now().minusYears(101));

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsSingaporePostalCodeNotSixDigits() {
        ClientCommand request = validCreateCommand();
        request.setCountry("SG");
        request.setPostalCode("12345");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsPhoneWhenCountryCodeDoesNotMatchProfileCountry() {
        ClientCommand request = validCreateCommand();
        request.setCountry("SG");
        request.setPhone("60123456789");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsPhoneWhenCountryMissing() {
        ClientCommand request = validCreateCommand();
        request.setCountry(null);
        request.setPhone("6591234567");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsPostalCodeWhenCountryMissing() {
        ClientCommand request = validCreateCommand();
        request.setCountry(null);
        request.setPostalCode("123456");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsUnsupportedCountryForPhoneAndPostalValidation() {
        ClientCommand request = validCreateCommand();
        request.setCountry("Atlantis");
        request.setPhone("6591234567");
        request.setPostalCode("123456");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientAcceptsUsZipPlus4Format() {
        ClientCommand request = validCreateCommand();
        request.setCountry("US");
        request.setPhone("14155552671");
        request.setPostalCode("02115-1234");
        stubSaveAndAssignId(6L);

        Long id = service.createClient(request, agentActor());
        assertEquals(6L, id);
    }

    @Test
    void createClientRejectsUsInvalidPostalFormat() {
        ClientCommand request = validCreateCommand();
        request.setCountry("US");
        request.setPhone("14155552671");
        request.setPostalCode("1234");

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsDuplicateEmail() {
        ClientCommand request = validCreateCommand();
        when(clientRepository.existsByEmailIgnoreCase("jane.doe@example.com")).thenReturn(true);

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsDuplicatePhoneAfterNormalization() {
        ClientCommand request = validCreateCommand();
        request.setPhone("+65 9123 4567");
        when(clientRepository.existsByPhone("6591234567")).thenReturn(true);

        assertThrows(ValidationException.class, () -> service.createClient(request, agentActor()));
    }

    @Test
    void createClientRejectsNonAgentRole() {
        RequestActor admin = new RequestActor("admin-1", EnumSet.of(UserRole.ADMIN));
        ClientCommand request = validCreateCommand();

        assertThrows(ForbiddenException.class, () -> service.createClient(request, admin));
    }

    @Test
    void updateClientWithoutClientIdFailsValidation() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientCommand request = new ClientCommand();
        request.setFirstName("John");
        request.setLastName("Smith");

        assertThrows(ValidationException.class, () -> service.updateClient(request, actor));
    }

    @Test
    @SuppressWarnings("null")
    void updateClientWithPartialFieldsSucceeds() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(5L);
        existing.setAgentId("agent-123");
        existing.setFirstName("Jane");
        existing.setLastName("Doe");
        existing.setDateOfBirth(LocalDate.now().minusYears(30));
        existing.setGender("Female");
        existing.setEmail("jane.doe@example.com");
        existing.setPhone("6591234567");
        existing.setAddress("123 Main Street");
        existing.setCity("Singapore");
        existing.setState("SG");
        existing.setCountry("Singapore");
        existing.setPostalCode("123456");

        when(clientRepository.findByClientIdAndAgentId(5L, "agent-123")).thenReturn(Optional.of(existing));
        when(clientRepository.save(any(ClientEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ClientCommand request = new ClientCommand();
        request.setClientId(5L);
        request.setFirstName("Janet");

        Long id = service.updateClient(request, actor);
        assertEquals(5L, id);
        assertEquals("Janet", existing.getFirstName());
        assertEquals("Doe", existing.getLastName());
    }

    @Test
    void updateVerificationStatusDisallowsRegression() {
        RequestActor actor = new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
        ClientEntity existing = new ClientEntity();
        existing.setClientId(10L);
        existing.setAgentId("agent-123");
        existing.setVerificationStatus(VerificationStatus.VERIFIED);
        when(clientRepository.findByClientIdAndAgentId(10L, "agent-123")).thenReturn(Optional.of(existing));

        assertThrows(ValidationException.class,
                () -> service.updateVerificationStatus(10L, VerificationStatus.PENDING, actor));
    }

    @Test
    void getClientAsWrongOwnerReturnsNotFound() {
        RequestActor actor = new RequestActor("agent-456", EnumSet.of(UserRole.AGENT));
        when(clientRepository.findByClientIdAndAgentId(11L, "agent-456")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.getClient(11L, actor));
    }

    @Test
    void getClientWithNonAgentRoleIsForbidden() {
        RequestActor admin = new RequestActor("admin-1", EnumSet.of(UserRole.ADMIN));
        assertThrows(ForbiddenException.class, () -> service.getClient(11L, admin));
    }

    private RequestActor agentActor() {
        return new RequestActor("agent-123", EnumSet.of(UserRole.AGENT));
    }

    private ClientCommand validCreateCommand() {
        ClientCommand request = new ClientCommand();
        request.setFirstName("Jane");
        request.setLastName("Doe");
        request.setDateOfBirth(LocalDate.now().minusYears(30));
        request.setGender("Female");
        request.setEmail("jane.doe@example.com");
        request.setPhone("6591234567");
        request.setAddress("123 Main Street");
        request.setCity("Singapore");
        request.setState("SG");
        request.setCountry("SG");
        request.setPostalCode("123456");
        return request;
    }

    @SuppressWarnings("null")
    private void stubSaveAndAssignId(Long id) {
        when(clientRepository.saveAndFlush(any(ClientEntity.class))).thenAnswer(invocation -> {
            ClientEntity entity = Objects.requireNonNull(
                    invocation.getArgument(0, ClientEntity.class), "saved entity");
            entity.setClientId(id);
            return entity;
        });
    }
}
