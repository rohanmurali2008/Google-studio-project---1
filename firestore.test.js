const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_studio_1";
const BOB_UID = "bob_studio_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function sampleProject(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    title: "Sky Runner 3D",
    prompt: "Floating neon sky-runner parkour with spinning energy rings",
    genre: "Parkour",
    status: "ready",
    pipelineMode: "relay",
    activeAgents: ["director", "world", "physics", "shader", "qa"],
    directorSummary: "High-speed aerial platformer over glowing basalt islands.",
    coreLoop: "Sprint, jump between floating pads, collect rings, reach the beacon.",
    winCondition: "Touch the coral beacon tower after collecting rings.",
    cameraStyle: "Elevated chase isometric camera",
    skyColor: "#0B0F17",
    groundColor: "#141C2B",
    gridColor: "#22D3EE",
    fogColor: "#0F172A",
    accentColor: "#FF6B4A",
    gravity: 16.0,
    moveSpeed: 9.0,
    jumpForce: 10.5,
    scorePerItem: 100,
    controlsSummary: "Use D-pad to steer and Jump button to leap.",
    hudObjective: "Reach the Beacon",
    kotlinScript: "fun onTick(dt: Float) { }",
    lightingRig: "Cool cyan key light with warm coral rim light",
    musicMood: "Ambient synth pulse",
    sfxNotes: "Chime on ring pickup, whoosh on jump",
    qaScore: 88,
    qaSummary: "Strong vertical readability and clean sightlines.",
    qaTips: ["Add a mid-air checkpoint crystal", "Increase jump tolerance"],
    entityCount: 1,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function sampleEntity(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    name: "Beacon Tower",
    shape: "pyramid",
    role: "goal",
    motion: "pulse",
    x: 0.0,
    y: 1.5,
    z: -8.0,
    scaleX: 1.6,
    scaleY: 3.0,
    scaleZ: 1.6,
    rotY: 45.0,
    colorHex: "#FF6B4A",
    emissive: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function sampleMessage(userId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    fromAgent: "director",
    toAgent: "world",
    summary: "Game brief handed off",
    detail: "Passed genre, camera style, and palette notes to World Architect.",
    stageOrder: 1,
    status: "done",
    createdAt: now,
    ...overrides,
  };
}

function sampleAgentConfig(userId, agentId, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId,
    agentId,
    enabled: true,
    customDirective: "Focus on bold silhouettes and crisp readability.",
    connectedTo: ["world"],
    updatedAt: now,
    ...overrides,
  };
}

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
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("projects").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_1")
      .set(sampleProject(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("agentConfigs").get()
  );
});

test("Owner can CRUD projects, entities, messages, and agentConfigs", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const projectRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("projects")
    .doc("proj_alpha");

  await assertSucceeds(projectRef.set(sampleProject(ALICE_UID)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").get()
  );

  // Partial update preserves createdAt and userId
  await assertSucceeds(
    projectRef.update({
      title: "Sky Runner 3D Deluxe",
      qaScore: 94,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Entity create, list, update, delete
  const entityRef = projectRef.collection("entities").doc("ent_1");
  await assertSucceeds(entityRef.set(sampleEntity(ALICE_UID)));
  await assertSucceeds(projectRef.collection("entities").get());
  await assertSucceeds(
    entityRef.update({
      y: 2.5,
      colorHex: "#22D3EE",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Message create & list (update disallowed)
  const msgRef = projectRef.collection("messages").doc("msg_1");
  await assertSucceeds(msgRef.set(sampleMessage(ALICE_UID)));
  await assertSucceeds(projectRef.collection("messages").get());
  await assertFails(msgRef.update({ summary: "Tampered" }));

  // AgentConfig create & update
  const cfgRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("agentConfigs")
    .doc("director");
  await assertSucceeds(cfgRef.set(sampleAgentConfig(ALICE_UID, "director")));
  await assertSucceeds(
    cfgRef.update({
      enabled: false,
      connectedTo: ["world", "shader"],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(entityRef.delete());
  await assertSucceeds(msgRef.delete());
  await assertSucceeds(projectRef.delete());
});

test("Cross-user reads and writes are strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("projects")
      .doc("bob_proj")
      .set(sampleProject(BOB_UID));
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("projects")
      .doc("bob_proj")
      .collection("entities")
      .doc("bob_ent")
      .set(sampleEntity(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("projects").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("projects")
      .doc("bob_proj")
      .get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("projects")
      .doc("bob_proj")
      .update({ title: "Hijacked", updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("projects")
      .doc("bob_proj")
      .collection("entities")
      .doc("bob_ent")
      .get()
  );
});

test("Validation blocks @DocumentId 'id', ghost fields, future timestamps, and bad enums", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const projectsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("projects");

  // Extra `id` field rejected
  await assertFails(
    projectsCol.doc("p_bad_id").set(sampleProject(ALICE_UID, { id: "p_bad_id" }))
  );

  // Ghost field rejected
  await assertFails(
    projectsCol.doc("p_ghost").set(sampleProject(ALICE_UID, { isAdmin: true }))
  );

  // Future timestamp rejected
  await assertFails(
    projectsCol
      .doc("p_future")
      .set(sampleProject(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Invalid pipelineMode enum rejected
  await assertFails(
    projectsCol
      .doc("p_enum")
      .set(sampleProject(ALICE_UID, { pipelineMode: "chaos" }))
  );

  // Invalid hex color rejected
  await assertFails(
    projectsCol
      .doc("p_hex")
      .set(sampleProject(ALICE_UID, { skyColor: "not-a-color" }))
  );

  // Invalid shape on entity rejected
  await assertFails(
    projectsCol
      .doc("p_ok")
      .collection("entities")
      .doc("e_bad")
      .set(sampleEntity(ALICE_UID, { shape: "teapot" }))
  );

  // Immutable createdAt mutation rejected
  await assertSucceeds(projectsCol.doc("p_immut").set(sampleProject(ALICE_UID)));
  await assertFails(
    projectsCol.doc("p_immut").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
});
