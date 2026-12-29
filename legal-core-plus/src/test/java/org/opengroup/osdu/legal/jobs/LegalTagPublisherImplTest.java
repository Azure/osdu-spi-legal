package org.opengroup.osdu.legal.jobs;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.opengroup.osdu.core.common.model.http.DpsHeaders;
import org.opengroup.osdu.core.common.model.legal.StatusChangedTags;
import org.opengroup.osdu.core.common.model.legal.StatusChangedTag;
import org.opengroup.osdu.legal.config.AppServiceConfig;
import org.opengroup.osdu.legal.logging.AuditLogger;
import org.opengroup.osdu.oqm.core.OqmDriver;
import org.opengroup.osdu.oqm.core.model.OqmMessage;
import org.opengroup.osdu.oqm.core.model.OqmDestination;
import org.opengroup.osdu.oqm.core.model.OqmTopic;
public class LegalTagPublisherImplTest {
  private AuditLogger audit;
  private OqmDriver driver;
  private LegalTagPublisherImpl publisher;
  @Before public void setUp() {
    audit = mock(AuditLogger.class);
    driver = mock(OqmDriver.class);
    AppServiceConfig config = mock(AppServiceConfig.class);
    when(config.getPubSubLegalTagsTopic()).thenReturn("legal-changes");
    publisher = new LegalTagPublisherImpl(audit, config, driver);
    publisher.postConstruct();
  }
  private DpsHeaders headers(String correlation) {
    DpsHeaders headers = new DpsHeaders();
    headers.put(DpsHeaders.DATA_PARTITION_ID, "test-partition");
    if (correlation != null) headers.put(DpsHeaders.CORRELATION_ID, correlation);
    return headers;
  }
  @Test public void publish_preservesPayloadRoutingAndCorrelationAndAuditsSuccess() throws Exception {
    StatusChangedTags tags = new StatusChangedTags();
    tags.setStatusChangedTags(List.of(
        new StatusChangedTag("valid-tag", LegalTagCompliance.compliant),
        new StatusChangedTag("invalid-tag", LegalTagCompliance.incompliant)));
    publisher.publish("project", headers("request-1"), tags);
    ArgumentCaptor<OqmMessage> message = ArgumentCaptor.forClass(OqmMessage.class);
    ArgumentCaptor<OqmTopic> topic = ArgumentCaptor.forClass(OqmTopic.class);
    ArgumentCaptor<OqmDestination> destination = ArgumentCaptor.forClass(OqmDestination.class);
    verify(driver).publish(message.capture(), topic.capture(), destination.capture());
    assertEquals("legal-changes", topic.getValue().getName());
    assertEquals("test-partition", destination.getValue().getPartitionId());
    assertEquals(JsonParser.parseString("{\"statusChangedTags\":[{\"changedTagName\":\"valid-tag\",\"changedTagStatus\":\"compliant\"},{\"changedTagName\":\"invalid-tag\",\"changedTagStatus\":\"incompliant\"}]}"),
        JsonParser.parseString(message.getValue().getData()));
    assertEquals("request-1", message.getValue().getAttributes().get(DpsHeaders.CORRELATION_ID));
    assertEquals("test-partition", message.getValue().getAttributes().get(DpsHeaders.ACCOUNT_ID));
    assertEquals("test-partition", message.getValue().getAttributes().get(DpsHeaders.DATA_PARTITION_ID));
    ArgumentCaptor<List<String>> details = ArgumentCaptor.forClass(List.class);
    verify(audit).publishedStatusChangeSuccess(details.capture());
    assertEquals(tags.toString(), details.getValue().get(1));
    assertTrue(Long.parseLong(details.getValue().get(0)) > 0);
  }
  @Test public void publish_generatesMissingCorrelation() throws Exception {
    DpsHeaders headers = headers(null);
    publisher.publish("project", headers, new StatusChangedTags());
    assertNotNull(headers.getCorrelationId());
    assertFalse(headers.getCorrelationId().isEmpty());
    ArgumentCaptor<OqmMessage> message = ArgumentCaptor.forClass(OqmMessage.class);
    verify(driver).publish(message.capture(), any(), any());
    assertEquals(headers.getCorrelationId(), message.getValue().getAttributes().get(DpsHeaders.CORRELATION_ID));
  }
  @Test public void publish_propagatesDriverFailureWithoutSuccessAudit() throws Exception {
    RuntimeException failure = new IllegalStateException("queue unavailable");
    doThrow(failure).when(driver).publish(any(OqmMessage.class), any(OqmTopic.class), any(OqmDestination.class));
    assertSame(failure, assertThrows(RuntimeException.class,
        () -> publisher.publish("project", headers("request-2"), new StatusChangedTags())));
    verifyNoInteractions(audit);
  }
}
