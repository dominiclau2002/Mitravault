package com.scrooge.clientservice.unit.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrooge.clientservice.config.ReassignmentProperties;
import com.scrooge.clientservice.entity.ClientReassignmentInboxEntity;
import com.scrooge.clientservice.repository.ClientReassignmentInboxRepository;
import com.scrooge.clientservice.service.ReassignmentInboxPoller;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

@ExtendWith(MockitoExtension.class)
class ReassignmentInboxPollerTest {

    @Mock
    private SqsClient sqsClient;

    @Mock
    private ClientReassignmentInboxRepository inboxRepository;

    private ReassignmentProperties properties;
    private ReassignmentInboxPoller poller;

    @BeforeEach
    void setUp() {
        properties = new ReassignmentProperties();
        properties.setQueueUrl("http://localstack:4566/000000000000/client-agent-reassignment");
        properties.setMaxMessages(10);
        poller = new ReassignmentInboxPoller(sqsClient, new ObjectMapper(), properties, inboxRepository);
    }

    @Test
    void successfulIngestDeletesMessage() {
        String body = """
                {
                  "eventId":"evt-100",
                  "disabledAgentId":"agent-disabled",
                  "replacementAgentIds":["agent-A","agent-B"],
                  "changedBy":"admin-1",
                  "changeReason":"agent_disabled"
                }
                """;
        Message msg = Message.builder().messageId("m-1").receiptHandle("rh-1").body(body).build();
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(msg).build());

        poller.poll();

        verify(inboxRepository).save(any());
        verify(sqsClient).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void malformedPayloadDoesNotDeleteMessage() {
        String body = "{\"disabledAgentId\":\"agent-disabled\"}";
        Message msg = Message.builder().messageId("m-2").receiptHandle("rh-2").body(body).build();
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(msg).build());

        poller.poll();

        verify(inboxRepository, never()).save(any());
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void blankQueueUrlSkipsPolling() {
        properties.setQueueUrl("   ");

        poller.poll();

        verify(sqsClient, never()).receiveMessage(any(ReceiveMessageRequest.class));
        verify(inboxRepository, never()).save(any());
    }

    @Test
    void duplicateEventDeletesMessageAndDoesNotFailIngest() {
        String body = """
                {
                  "eventId":"evt-dup",
                  "disabledAgentId":"agent-disabled",
                  "replacementAgentIds":["agent-A"],
                  "changedBy":"admin-1",
                  "changeReason":"agent_disabled"
                }
                """;
        Message msg = Message.builder().messageId("m-dup").receiptHandle("rh-dup").body(body).build();
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(msg).build());
        when(inboxRepository.save(any(ClientReassignmentInboxEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate"));

        poller.poll();

        verify(sqsClient).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void persistenceFailureDoesNotDeleteMessage() {
        String body = """
                {
                  "eventId":"evt-transient",
                  "disabledAgentId":"agent-disabled",
                  "replacementAgentIds":["agent-A"],
                  "changedBy":"admin-1",
                  "changeReason":"agent_disabled"
                }
                """;
        Message msg = Message.builder().messageId("m-transient").receiptHandle("rh-transient").body(body).build();
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(msg).build());
        when(inboxRepository.save(any(ClientReassignmentInboxEntity.class)))
                .thenThrow(new RuntimeException("db unavailable"));

        poller.poll();

        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void maxMessagesBelowOneIsClampedToOne() {
        properties.setMaxMessages(0);
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().build());

        poller.poll();

        ArgumentCaptor<ReceiveMessageRequest> captor = ArgumentCaptor.forClass(ReceiveMessageRequest.class);
        verify(sqsClient).receiveMessage(captor.capture());
        Assertions.assertEquals(1, captor.getValue().maxNumberOfMessages());
    }

    @Test
    void maxMessagesAboveTenIsClampedToTen() {
        properties.setMaxMessages(100);
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().build());

        poller.poll();

        ArgumentCaptor<ReceiveMessageRequest> captor = ArgumentCaptor.forClass(ReceiveMessageRequest.class);
        verify(sqsClient).receiveMessage(captor.capture());
        Assertions.assertEquals(10, captor.getValue().maxNumberOfMessages());
    }

    @Test
    void maxMessagesUsesConfiguredValueWhenWithinSqsRange() {
        properties.setMaxMessages(5);
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().build());

        poller.poll();

        ArgumentCaptor<ReceiveMessageRequest> captor = ArgumentCaptor.forClass(ReceiveMessageRequest.class);
        verify(sqsClient).receiveMessage(captor.capture());
        Assertions.assertEquals(5, captor.getValue().maxNumberOfMessages());
    }

    @Test
    void ingestsOnlyValidMessagesFromMixedBatch() {
        Message valid = Message.builder()
                .messageId("m-valid")
                .receiptHandle("rh-valid")
                .body("""
                        {"eventId":"evt-valid","disabledAgentId":"agent-disabled","replacementAgentIds":["agent-A"]}
                        """)
                .build();
        Message invalid = Message.builder()
                .messageId("m-invalid")
                .receiptHandle("rh-invalid")
                .body("{\"disabledAgentId\":\"agent-disabled\"}")
                .build();
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(valid, invalid).build());

        poller.poll();

        verify(inboxRepository, times(1)).save(any(ClientReassignmentInboxEntity.class));
        verify(sqsClient, times(1)).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void trimsEventIdBeforePersisting() {
        Message msg = Message.builder()
                .messageId("m-trim")
                .receiptHandle("rh-trim")
                .body("""
                        {"eventId":"  evt-trim  ","disabledAgentId":"agent-disabled","replacementAgentIds":["agent-A"]}
                        """)
                .build();
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(msg).build());

        poller.poll();

        ArgumentCaptor<ClientReassignmentInboxEntity> captor =
                ArgumentCaptor.forClass(ClientReassignmentInboxEntity.class);
        verify(inboxRepository).save(captor.capture());
        Assertions.assertEquals("evt-trim", captor.getValue().getEventId());
    }
}
