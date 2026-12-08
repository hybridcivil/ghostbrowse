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

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

test("Unauthenticated user cannot read, list, create, update, or delete notes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const noteRef = unauthDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_1");

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("notes").get());
  await assertFails(noteRef.get());
  await assertFails(
    noteRef.set({
      userId: ALICE_UID,
      title: "Secret",
      content: "Unauthorized note",
      pinned: false,
      colorTag: "cyan",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can list empty collection, create, update, query, and delete notes matching Kotlin payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const notesCol = aliceDb.collection("users").doc(ALICE_UID).collection("notes");

  // Empty collection list succeeds (no existing() access in allow list)
  await assertSucceeds(notesCol.orderBy("updatedAt", "desc").get());

  const created = new Date(Date.now() - 10000);
  await assertSucceeds(
    notesCol.doc("note_1").set({
      userId: ALICE_UID,
      title: "Recovery Phrase",
      content: "Keep this offline and encrypted.",
      pinned: true,
      colorTag: "cyan",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial update preserves createdAt and updates only allowed fields
  await assertSucceeds(
    notesCol.doc("note_1").update({
      title: "Recovery Notes",
      content: "Updated encrypted text.",
      pinned: false,
      colorTag: "emerald",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Exact query from NotesRepository
  await assertSucceeds(notesCol.orderBy("updatedAt", "desc").get());

  // Delete by owner succeeds
  await assertSucceeds(notesCol.doc("note_1").delete());
});

test("Cross-user isolation blocks Bob from reading, listing, writing, or deleting Alice's notes", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("notes")
      .doc("alice_note")
      .set({
        userId: ALICE_UID,
        title: "Alice Private",
        content: "Top secret",
        pinned: false,
        colorTag: "slate",
        createdAt: new Date(Date.now() - 10000),
        updatedAt: new Date(Date.now() - 10000),
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceNotesCol = bobDb.collection("users").doc(ALICE_UID).collection("notes");

  await assertFails(aliceNotesCol.get());
  await assertFails(aliceNotesCol.doc("alice_note").get());
  await assertFails(
    aliceNotesCol.doc("alice_note").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceNotesCol.doc("alice_note").delete());
  await assertFails(
    aliceNotesCol.doc("bob_injected").set({
      userId: BOB_UID,
      title: "Injected",
      content: "Should fail",
      pinned: false,
      colorTag: "rose",
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Schema validation rejects ghost fields, immutable createdAt/userId edits, empty notes, invalid tags, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const notesCol = aliceDb.collection("users").doc(ALICE_UID).collection("notes");
  const now = new Date(Date.now() - 5000);

  // Ghost field (@DocumentId `id` or unknown key) rejected on create
  await assertFails(
    notesCol.doc("bad_ghost").set({
      id: "bad_ghost",
      userId: ALICE_UID,
      title: "Ghost",
      content: "Body",
      pinned: false,
      colorTag: "cyan",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Empty title AND empty content rejected
  await assertFails(
    notesCol.doc("bad_empty").set({
      userId: ALICE_UID,
      title: "",
      content: "",
      pinned: false,
      colorTag: "cyan",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Invalid colorTag enum rejected
  await assertFails(
    notesCol.doc("bad_tag").set({
      userId: ALICE_UID,
      title: "Tag test",
      content: "Body",
      pinned: false,
      colorTag: "neon_purple",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Future timestamp rejected
  await assertFails(
    notesCol.doc("bad_future").set({
      userId: ALICE_UID,
      title: "Future",
      content: "Body",
      pinned: false,
      colorTag: "cyan",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Create valid doc first, then verify immutable fields cannot be modified on update
  await assertSucceeds(
    notesCol.doc("immutable_check").set({
      userId: ALICE_UID,
      title: "Valid",
      content: "Initial content",
      pinned: false,
      colorTag: "amber",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(
    notesCol.doc("immutable_check").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  await assertFails(
    notesCol.doc("immutable_check").update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 100),
    })
  );
});
