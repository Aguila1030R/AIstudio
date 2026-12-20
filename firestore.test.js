const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validCoveragePayload(uid, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    ownerUid: uid,
    meshNodeId: "BC-NODE-01",
    displayName: "BlueChat Alice",
    visibility: "PUBLIC",
    latitude: 19.4326,
    longitude: -99.1332,
    localRadiusMeters: 450,
    bridgeNodesCount: 2,
    maxHopCount: 2,
    coverageAreaKm2: 0.64,
    longRangePhy: true,
    connectedNodeIds: ["BC-BRIDGE-02", "BC-BRIDGE-03"],
    createdAt: past,
    updatedAt: past,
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

test("Authenticated owner: valid create, partial update, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb.collection("coverage_nodes").doc(ALICE_UID);

  await assertSucceeds(docRef.set(validCoveragePayload(ALICE_UID)));

  await assertSucceeds(
    docRef.update({
      latitude: 19.435,
      longitude: -99.135,
      bridgeNodesCount: 3,
      maxHopCount: 3,
      localRadiusMeters: 900,
      coverageAreaKm2: 2.54,
      connectedNodeIds: ["BC-BRIDGE-02", "BC-BRIDGE-03", "BC-BRIDGE-04"],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(docRef.delete());
});

test("Worldwide read: public filtered query succeeds for unauthenticated & other users; unfiltered fails", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("coverage_nodes")
      .doc(ALICE_UID)
      .set(validCoveragePayload(ALICE_UID));
  });

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertSucceeds(
    unauthDb.collection("coverage_nodes").where("visibility", "==", "PUBLIC").get()
  );
  await assertSucceeds(unauthDb.collection("coverage_nodes").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("coverage_nodes").get());

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertSucceeds(
    bobDb.collection("coverage_nodes").where("visibility", "==", "PUBLIC").get()
  );
});

test("Security bounds: unauthenticated write and cross-user write/delete are denied", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("coverage_nodes").doc(ALICE_UID).set(validCoveragePayload(ALICE_UID))
  );

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("coverage_nodes")
      .doc(ALICE_UID)
      .set(validCoveragePayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("coverage_nodes").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDb.collection("coverage_nodes").doc(ALICE_UID).delete());
  await assertFails(
    bobDb.collection("coverage_nodes").doc(ALICE_UID).set(validCoveragePayload(BOB_UID))
  );
});

test("Schema validation: rejects extra fields, future timestamps, invalid coords, immutable changes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb.collection("coverage_nodes").doc(ALICE_UID);

  // Extra ghost field (shadow write)
  await assertFails(
    docRef.set(validCoveragePayload(ALICE_UID, { isVerified: true }))
  );
  // Out-of-range latitude
  await assertFails(
    docRef.set(validCoveragePayload(ALICE_UID, { latitude: 120.0 }))
  );
  // Oversized displayName
  await assertFails(
    docRef.set(validCoveragePayload(ALICE_UID, { displayName: "A".repeat(41) }))
  );
  // Future timestamp
  await assertFails(
    docRef.set(validCoveragePayload(ALICE_UID, { updatedAt: new Date(Date.now() + 60000) }))
  );
  // Too many connected bridge IDs
  await assertFails(
    docRef.set(
      validCoveragePayload(ALICE_UID, {
        connectedNodeIds: Array.from({ length: 21 }, (_, i) => `N${i}`),
      })
    )
  );

  // Create valid doc then reject createdAt mutation
  await assertSucceeds(docRef.set(validCoveragePayload(ALICE_UID)));
  await assertFails(
    docRef.update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});
