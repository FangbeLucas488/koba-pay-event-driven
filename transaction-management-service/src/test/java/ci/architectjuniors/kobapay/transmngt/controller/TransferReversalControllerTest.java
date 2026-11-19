package ci.architectjuniors.kobapay.transmngt.controller;

import ci.architectjuniors.kobapay.common.exception.BusinessRuleException;
import ci.architectjuniors.kobapay.common.exception.ResourceNotFoundException;
import ci.architectjuniors.kobapay.transmngt.service.transferReversal.TransferReversalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;

import static ci.architectjuniors.kobapay.transmngt.controller.ControllerTestSupport.TRANSFER_REFERENCE;
import static ci.architectjuniors.kobapay.transmngt.controller.ControllerTestSupport.pendingDeposit;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("TransferReversalController")
class TransferReversalControllerTest {

    private static final String URL =
            "/transfers/" + TRANSFER_REFERENCE + "/reversal";

    @Mock
    private TransferReversalService reversalService;

    @InjectMocks
    private TransferReversalController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.mockMvc(controller);
    }

    @Test
    @DisplayName("POST /{ref}/reversal: 202 with a pending refund")
    void reverse_shouldReturn202() throws Exception {
        when(reversalService.reverse(TRANSFER_REFERENCE))
                .thenReturn(pendingDeposit(200L));

        mockMvc.perform(post(URL))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(200))
                .andExpect(jsonPath("$.status").value("PENDING"));

        verify(reversalService).reverse(TRANSFER_REFERENCE);
    }

    @Test
    @DisplayName("POST /{ref}/reversal: 400 when the reference is not a UUID")
    void reverse_shouldReturn400WhenReferenceInvalid() throws Exception {
        mockMvc.perform(post("/transfers/pas-un-uuid/reversal"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("Paramètre 'transferReference' invalide"));

        verifyNoInteractions(reversalService);
    }

    @Test
    @DisplayName("POST /{ref}/reversal: 404 when the transfer is unknown")
    void reverse_shouldReturn404() throws Exception {
        when(reversalService.reverse(TRANSFER_REFERENCE))
                .thenThrow(new ResourceNotFoundException("Transfert", TRANSFER_REFERENCE));

        mockMvc.perform(post(URL))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.path").value(URL));
    }

    @Test
    @DisplayName("POST /{ref}/reversal: 409 when already reversed or not the sender's latest transaction")
    void reverse_shouldReturn409() throws Exception {
        when(reversalService.reverse(TRANSFER_REFERENCE))
                .thenThrow(new BusinessRuleException(
                        "Ce transfert a déjà été annulé ou une annulation est en cours"
                ));

        mockMvc.perform(post(URL))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Ce transfert a déjà été annulé ou une annulation est en cours"));
    }
}
