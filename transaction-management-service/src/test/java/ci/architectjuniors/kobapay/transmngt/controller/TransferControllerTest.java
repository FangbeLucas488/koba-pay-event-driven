package ci.architectjuniors.kobapay.transmngt.controller;

import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransactionResponse;
import ci.architectjuniors.kobapay.transmngt.model.dto.TransferRequest;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionStatus;
import ci.architectjuniors.kobapay.transmngt.model.entity.TransactionType;
import ci.architectjuniors.kobapay.transmngt.service.transfer.TransferService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static ci.architectjuniors.kobapay.transmngt.controller.ControllerTestSupport.TRANSFER_REFERENCE;
import static ci.architectjuniors.kobapay.transmngt.controller.ControllerTestSupport.REFERENCE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class TransferControllerTest {

    private static final String URL = "/transfers";
    private static final String BODY = "{\"recipientPhoneNumber\":\"0712345678\",\"amount\":5000}";

    @Mock
    private TransferService transferService;

    @InjectMocks
    private TransferController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.mockMvc(controller);
        ControllerTestSupport.authenticateAs(1L, Role.USER);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void transferReturnsAcceptedWithWalletDetailsPendingResolution() throws Exception {
        when(transferService.transfer(eq(1L), any(TransferRequest.class))).thenReturn(pendingTransfer(100L));

        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.type").value("WITHDRAWAL"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.transferReference").value(TRANSFER_REFERENCE.toString()))
                .andExpect(jsonPath("$.walletId").value(nullValue()))
                .andExpect(jsonPath("$.ownerName").value(nullValue()))
                .andExpect(jsonPath("$.counterparty").value(nullValue()));
    }

    @Test
    void transferUsesTheAuthenticatedUserAndPassesTheRequestBody() throws Exception {
        ControllerTestSupport.authenticateAs(77L, Role.USER);
        when(transferService.transfer(eq(77L), any())).thenReturn(pendingTransfer(100L));

        mockMvc.perform(post(URL)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"recipientPhoneNumber":"0712345678","amount":5000,"senderUserId":1}
                        """));

        ArgumentCaptor<TransferRequest> captor = ArgumentCaptor.forClass(TransferRequest.class);
        verify(transferService).transfer(eq(77L), captor.capture());
        assertThat(captor.getValue().recipientPhoneNumber()).isEqualTo("0712345678");
        assertThat(captor.getValue().amount()).isEqualByComparingTo(new BigDecimal("5000"));
    }

    @Test
    void transferRejectsInvalidRequestData() throws Exception {
        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipientPhoneNumber\":\"123\",\"amount\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.recipientPhoneNumber").exists())
                .andExpect(jsonPath("$.fieldErrors.amount").exists());

        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(transferService);
    }

    @Test
    void transferRejectsMissingOrUnreadableBodies() throws Exception {
        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("["))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(transferService);
    }

    private static TransactionResponse pendingTransfer(Long id) {
        return new TransactionResponse(
                id,
                REFERENCE,
                null,
                TransactionType.WITHDRAWAL,
                TransactionStatus.PENDING,
                new BigDecimal("5000"),
                null,
                null,
                null,
                TRANSFER_REFERENCE,
                null,
                null,
                null,
                null,
                null);
    }
}
