package com.etendoerp.copilot.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.codehaus.jettison.json.JSONObject;
import org.junit.Test;
import org.openbravo.base.exception.OBException;

/**
 * {@code /executeTool} hands the usage a tool reported (what its model call cost) to the usage hooks
 * and answers the caller without it.
 */
public class RestServiceToolUsageTest {

  private static final String TOOL_NAME = "tool_name";
  private static final String OCR_TOOL = "SimpleOcrTool";

  private final List<Object[]> received = new ArrayList<>();
  private final RestService.ToolUsageSink sink = (tool, agent, usage, ms) ->
      received.add(new Object[] { tool, agent, usage, ms });

  /**
   * The usage is handed to the hooks and stripped from the answer sent to the browser.
   *
   * @throws Exception if the JSON fixtures cannot be built or read
   */
  @Test
  public void theUsageIsRecordedAndNeverReachesTheCaller() throws Exception {
    String body = "{\"answer\":\"{\\\"total\\\":10}\",\"usage\":{\"model\":\"gemini/m\","
        + "\"inputTokens\":3,\"outputTokens\":12,\"costUsd\":4.7E-5}}";
    JSONObject request = new JSONObject().put(TOOL_NAME, OCR_TOOL).put("agent_id", "A1");

    String answer = RestService.takeToolUsage(body, request, 820L, sink);

    JSONObject sent = new JSONObject(answer);
    assertFalse(sent.has("usage"));
    assertEquals("{\"total\":10}", sent.getString("answer"));
    assertEquals(1, received.size());
    assertEquals(OCR_TOOL, received.get(0)[0]);
    assertEquals("A1", received.get(0)[1]);
    assertEquals(4.7E-5, ((JSONObject) received.get(0)[2]).getDouble("costUsd"), 0);
    assertEquals(820L, received.get(0)[3]);
  }

  /**
   * An answer without usage, or one that is not JSON, is sent as is and records nothing.
   *
   * @throws Exception if the JSON fixtures cannot be built or read
   */
  @Test
  public void anAnswerWithoutUsageIsSentUntouchedAndRecordsNothing() throws Exception {
    JSONObject request = new JSONObject().put(TOOL_NAME, "OtherTool");
    String plain = "{\"answer\":\"x\"}";
    String notJson = "Internal error";

    assertEquals(plain, RestService.takeToolUsage(plain, request, 1L, sink));
    assertEquals(notJson, RestService.takeToolUsage(notJson, request, 1L, sink));
    assertEquals(0, received.size());
  }

  /**
   * A hook that throws never changes what the caller receives.
   *
   * @throws Exception if the JSON fixtures cannot be built or read
   */
  @Test
  public void aFailingHookNeverChangesTheAnswer() throws Exception {
    JSONObject request = new JSONObject().put(TOOL_NAME, OCR_TOOL);
    String body = "{\"answer\":\"x\",\"usage\":{\"costUsd\":0.1}}";

    String answer = RestService.takeToolUsage(body, request, 1L, (tool, agent, usage, ms) -> {
      throw new IllegalStateException("database down");
    });

    assertEquals("x", new JSONObject(answer).getString("answer"));
    assertNull(new JSONObject(answer).optJSONObject("usage"));
  }

  /** The /executeTool limit is 90 s unless a positive number of seconds is configured. */
  @Test
  public void executeToolTimeoutDefaultsTo90SecondsAndIsConfigurable() {
    assertEquals(Duration.ofSeconds(90), RestService.executeToolTimeout(new Properties()));
    for (String bad : new String[] { "abc", "0", "-5", " " }) {
      Properties p = new Properties();
      p.setProperty(RestService.EXECUTE_TOOL_TIMEOUT_PROPERTY, bad);
      assertEquals(bad, Duration.ofSeconds(90), RestService.executeToolTimeout(p));
    }
    Properties p = new Properties();
    p.setProperty(RestService.EXECUTE_TOOL_TIMEOUT_PROPERTY, "30");
    assertEquals(Duration.ofSeconds(30), RestService.executeToolTimeout(p));
  }

  /** A timeout is found through the causes; other errors and null are not timeouts. */
  @Test
  public void isTimeoutLooksThroughTheCauses() {
    assertTrue(RestService.isTimeout(new OBException(new HttpTimeoutException("t"))));
    assertTrue(RestService.isTimeout(new OBException(new RuntimeException(new HttpTimeoutException("t")))));
    assertFalse(RestService.isTimeout(new OBException(new IOException("x"))));
    assertFalse(RestService.isTimeout(null));
  }
}
