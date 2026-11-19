package ci.architectjuniors.kobapay.transmngt.controller;

import ci.architectjuniors.kobapay.common.dto.PageResponse;
import ci.architectjuniors.kobapay.common.exception.BusinessRuleException;
import ci.architectjuniors.kobapay.common.exception.ResourceNotFoundException;
import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionCreateRequest;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionUpdateRequest;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.service.transaction.TransactionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static ci.architectjuniors.kobapay.transmngt.controller.ControllerTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("TransactionController")
class TransactionControllerTest {

    private static final String BASE = "/transactions";

    @Mock
    private TransactionService transactionService;

    @InjectMocks
    private TransactionController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.mockMvc(controller);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    @DisplayName("POST: 202 with a pending transaction and unresolved wallet owner")
    void create_shouldReturn202WithPendingTransaction() throws Exception {
        when(transactionService.create(any(TransactionCreateRequest.class)))
                .thenReturn(pendingDeposit(100L));

        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"walletId":1,"type":"DEPOSIT","amount":5000,"description":"Dépôt Orange Money"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.reference").value(REFERENCE.toString()))
                .andExpect(jsonPath("$.type").value("DEPOSIT"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amount").value(5000))
                .andExpect(jsonPath("$.balanceAfter").doesNotExist())
                .andExpect(jsonPath("$.ownerName").doesNotExist());
    }

    @Test
    @DisplayName("POST: converts the JSON body to TransactionCreateRequest")
    void create_shouldBindRequestBody() throws Exception {
        when(transactionService.create(any()))
                .thenReturn(deposit(100L));

        mockMvc.perform(post(BASE)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"walletId":7,"type":"WITHDRAWAL","amount":1200}
                        """));

        ArgumentCaptor<TransactionCreateRequest> captor =
                ArgumentCaptor.forClass(TransactionCreateRequest.class);
        verify(transactionService).create(captor.capture());

        assertThat(captor.getValue().walletId()).isEqualTo(7L);
        assertThat(captor.getValue().type()).isEqualTo(TransactionType.WITHDRAWAL);
        assertThat(captor.getValue().amount()).isEqualByComparingTo("1200");
        assertThat(captor.getValue().description()).isNull();
    }

    @Test
    @DisplayName("POST: 400 with field errors when the request is invalid")
    void create_shouldReturn400WhenInvalid() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"walletId\":1,\"amount\":0.5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Données de la requête invalides"))
                .andExpect(jsonPath("$.fieldErrors.type").exists())
                .andExpect(jsonPath("$.fieldErrors.amount").exists())
                .andExpect(jsonPath("$.path").value(BASE));

        verifyNoInteractions(transactionService);
    }

    @Test
    @DisplayName("POST: 400 when the JSON is malformed or the type is unknown")
    void create_shouldReturn400WhenBodyUnreadable() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{pas du json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("Corps de la requête illisible ou mal formé"));

        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"walletId\":1,\"type\":\"VIREMENT\",\"amount\":10}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(transactionService);
    }

    @Test
    @DisplayName("POST: 202 while wallet details are unresolved")
    void create_shouldAcceptWhenWalletUnknown() throws Exception {
        when(transactionService.create(any()))
                .thenReturn(pendingDeposit(100L));

        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"walletId\":9,\"type\":\"DEPOSIT\",\"amount\":100}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @DisplayName("POST: 202 while the withdrawal balance is checked asynchronously")
    void create_shouldRemainPendingDuringBalanceCheck() throws Exception {
        when(transactionService.create(any()))
                .thenReturn(pendingDeposit(100L));

        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"walletId\":1,\"type\":\"WITHDRAWAL\",\"amount\":5000}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @DisplayName("POST: 202 while user-wallet-service is unavailable")
    void create_shouldRemainPendingWhenWalletServiceUnavailable() throws Exception {
        when(transactionService.create(any()))
                .thenReturn(pendingDeposit(100L));

        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"walletId\":1,\"type\":\"DEPOSIT\",\"amount\":100}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @DisplayName("GET /transactions: returns a JSON page and passes filters and pagination to the service")
    void findAll_shouldPassFiltersAndPageable() throws Exception {
        when(transactionService.findAll(any(), any(), any(Pageable.class)))
                .thenReturn(new PageResponse<>(List.of(deposit(100L)), 1, 5, 11, 3));

        mockMvc.perform(get(BASE)
                        .param("search", "awa")
                        .param("type", "DEPOSIT")
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(100))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(11))
                .andExpect(jsonPath("$.totalPages").value(3));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(transactionService).findAll(eq("awa"), eq(TransactionType.DEPOSIT), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
    }

    @Test
    @DisplayName("GET /transactions: defaults to 20 items sorted by descending date")
    void findAll_shouldUseDefaults() throws Exception {
        when(transactionService.findAll(any(), any(), any()))
                .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

        mockMvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(transactionService).findAll(eq(null), eq(null), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("createdAt")).isNotNull();
        assertThat(pageable.getValue().getSort().getOrderFor("createdAt").isDescending()).isTrue();
    }

    @Test
    @DisplayName("GET /transactions: 400 when the filter type is unknown")
    void findAll_shouldReturn400WhenTypeInvalid() throws Exception {
        mockMvc.perform(get(BASE).param("type", "VIREMENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Paramètre 'type' invalide"));
    }

    @Test
    @DisplayName("GET /me: uses the authenticated user's ID, never a request parameter")
    void findMine_shouldUseAuthenticatedUser() throws Exception {
        ControllerTestSupport.authenticateAs(42L, Role.USER);
        when(transactionService.findByUser(eq(42L), any(Pageable.class)))
                .thenReturn(new PageResponse<>(List.of(deposit(100L)), 0, 20, 1, 1));

        mockMvc.perform(get(BASE + "/me").param("userId", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(100));

        verify(transactionService).findByUser(eq(42L), any(Pageable.class));
    }

    @Test
    @DisplayName("GET /wallet/{walletId}: returns the wallet history")
    void findByWallet_shouldReturnPage() throws Exception {
        when(transactionService.findByWallet(eq(1L), any(Pageable.class)))
                .thenReturn(new PageResponse<>(List.of(deposit(100L)), 0, 20, 1, 1));

        mockMvc.perform(get(BASE + "/wallet/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].walletId").value(1));
    }

    @Test
    @DisplayName("GET /wallet/{walletId}: returns an empty page for no history and rejects a non-numeric ID")
    void findByWallet_shouldMapResults() throws Exception {
        when(transactionService.findByWallet(eq(99L), any()))
                .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

        mockMvc.perform(get(BASE + "/wallet/99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        mockMvc.perform(get(BASE + "/wallet/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Paramètre 'walletId' invalide"));
    }

    @Test
    @DisplayName("GET /{id}: returns a standalone deposit with no counterparty")
    void getById_shouldReturn200() throws Exception {
        when(transactionService.getById(100L)).thenReturn(deposit(100L));

        mockMvc.perform(get(BASE + "/100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.counterparty").doesNotExist());
    }

    @Test
    @DisplayName("GET /{id}: 404 when the transaction does not exist and 400 for an invalid ID")
    void getById_shouldMapErrors() throws Exception {
        when(transactionService.getById(99L))
                .thenThrow(new ResourceNotFoundException("Transaction", 99L));

        mockMvc.perform(get(BASE + "/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Transaction introuvable (id=99)"))
                .andExpect(jsonPath("$.path").value(BASE + "/99"));

        mockMvc.perform(get(BASE + "/abc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /reference/{reference}: maps found, unknown, and malformed references")
    void getByReference_shouldMapResults() throws Exception {
        UUID unknown = UUID.randomUUID();
        when(transactionService.getByReference(REFERENCE)).thenReturn(deposit(100L));
        when(transactionService.getByReference(unknown))
                .thenThrow(new ResourceNotFoundException("Transaction (référence)", unknown));

        mockMvc.perform(get(BASE + "/reference/" + REFERENCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value(REFERENCE.toString()));

        mockMvc.perform(get(BASE + "/reference/" + unknown))
                .andExpect(status().isNotFound());

        mockMvc.perform(get(BASE + "/reference/pas-un-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Paramètre 'reference' invalide"));
    }

    @Test
    @DisplayName("PATCH /{id}: updates the description")
    void updateDescription_shouldReturn200() throws Exception {
        when(transactionService.updateDescription(eq(100L), any(TransactionUpdateRequest.class)))
                .thenReturn(deposit(100L));

        mockMvc.perform(patch(BASE + "/100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Salaire d'octobre\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100));

        ArgumentCaptor<TransactionUpdateRequest> captor =
                ArgumentCaptor.forClass(TransactionUpdateRequest.class);
        verify(transactionService).updateDescription(eq(100L), captor.capture());
        assertThat(captor.getValue().description()).isEqualTo("Salaire d'octobre");
    }

    @Test
    @DisplayName("PATCH /{id}: maps invalid descriptions and unknown transactions")
    void updateDescription_shouldMapErrors() throws Exception {
        String tooLong = "x".repeat(256);
        mockMvc.perform(patch(BASE + "/100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"" + tooLong + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.description").exists());
        verifyNoInteractions(transactionService);

        when(transactionService.updateDescription(eq(99L), any()))
                .thenThrow(new ResourceNotFoundException("Transaction", 99L));
        mockMvc.perform(patch(BASE + "/99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"ok\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DELETE /{id}: 204 with no body")
    void delete_shouldReturn204() throws Exception {
        mockMvc.perform(delete(BASE + "/100"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(transactionService).delete(100L);
    }

    @Test
    @DisplayName("DELETE /{id}: maps immutable and unknown transactions")
    void delete_shouldMapErrors() throws Exception {
        doThrow(new BusinessRuleException("Une transaction aboutie (SUCCESS) est immuable"))
                .when(transactionService).delete(100L);
        doThrow(new ResourceNotFoundException("Transaction", 99L))
                .when(transactionService).delete(99L);

        mockMvc.perform(delete(BASE + "/100"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Une transaction aboutie (SUCCESS) est immuable"));

        mockMvc.perform(delete(BASE + "/99"))
                .andExpect(status().isNotFound());
    }
}
