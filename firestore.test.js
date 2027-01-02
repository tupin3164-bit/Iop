const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("conversations").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1").set({
      userId: ALICE_UID,
      title: "Test",
      provider: "GEMINI",
      modelId: "gemini-4-helium",
      systemPrompt: "Helpful assistant",
      messageCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("agentTasks").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings").get());
});

test("Owner can CRUD conversations and messages; rejects ghost fields and @DocumentId id", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  const convRef = aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1");
  await assertSucceeds(
    convRef.set({
      userId: ALICE_UID,
      title: "Multilingual chat",
      provider: "GEMINI",
      modelId: "gemini-4-helium",
      systemPrompt: "You are Universal AI Agent.",
      messageCount: 1,
      lastMessagePreview: "Hello world",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Empty/owned list succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("conversations").get());

  // Partial update succeeds
  await assertSucceeds(
    convRef.update({
      title: "Updated title",
      messageCount: 2,
      updatedAt: updated,
    })
  );

  // Immutable createdAt mutation fails
  await assertFails(
    convRef.update({
      createdAt: updated,
      updatedAt: updated,
    })
  );

  // Reject ghost field / @DocumentId id on create
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_2").set({
      id: "conv_2",
      userId: ALICE_UID,
      title: "Bad id",
      provider: "GEMINI",
      modelId: "gemini-4-helium",
      systemPrompt: "",
      messageCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_future").set({
      userId: ALICE_UID,
      title: "Future",
      provider: "GEMINI",
      modelId: "gemini-4-helium",
      systemPrompt: "",
      messageCount: 0,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Valid message create & edit
  const msgRef = convRef.collection("messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      userId: ALICE_UID,
      role: "USER",
      content: "السلام عليكم",
      modelUsed: "gemini-4-helium",
      providerUsed: "GEMINI",
      hasAttachment: false,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(msgRef.update({ content: "السلام عليكم ورحمة الله", edited: true, updatedAt: updated }));
  await assertSucceeds(convRef.collection("messages").get());

  // Cross-user access denied
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("conversations").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1").collection("messages").get()
  );
});

test("AgentTask enforces ownership, valid enum status, and terminal state lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  const taskRef = aliceDb.collection("users").doc(ALICE_UID).collection("agentTasks").doc("task_1");
  await assertSucceeds(
    taskRef.set({
      userId: ALICE_UID,
      goal: "Draft an app launch checklist",
      summary: "4-step launch plan ready for review.",
      status: "AWAITING_CONFIRMATION",
      steps: [
        {
          stepId: "s1",
          title: "Outline milestones",
          detail: "Define beta and release gates.",
          actionType: "PLAN",
          consequential: false,
          status: "PENDING",
          result: "",
        },
      ],
      requiresConfirmation: true,
      confirmed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Confirm and complete
  await assertSucceeds(
    taskRef.update({
      status: "COMPLETED",
      confirmed: true,
      summary: "Completed all steps.",
      updatedAt: updated,
    })
  );

  // Terminal state lock: subsequent update fails
  await assertFails(
    taskRef.update({
      status: "RUNNING",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Owner can delete
  await assertSucceeds(taskRef.delete());

  // Invalid status rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("agentTasks").doc("task_bad").set({
      userId: ALICE_UID,
      goal: "Invalid",
      summary: "",
      status: "UNKNOWN_STATUS",
      steps: [],
      requiresConfirmation: false,
      confirmed: false,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("UserPreferences enforces owner isolation and disallows API key fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  const prefRef = aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings");
  await assertSucceeds(
    prefRef.set({
      userId: ALICE_UID,
      selectedProvider: "GEMINI",
      selectedModelId: "gemini-4-helium",
      languageCode: "en",
      accentTheme: "AURORA",
      ttsEnabled: true,
      autoSpeakLive: true,
      systemPersona: "You are Universal AI Agent, a precise multilingual assistant.",
      historySyncEnabled: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject storing secrets/apiKey in Firestore
  await assertFails(
    prefRef.update({
      apiKey: "sk-should-never-sync",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings").get());

  // Valid update succeeds
  await assertSucceeds(
    prefRef.update({
      languageCode: "ur",
      accentTheme: "CYBER_CYAN",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
