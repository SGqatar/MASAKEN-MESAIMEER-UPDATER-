const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const WS_ID = "masaken_mesaimeer_main";
const OWNER_1_UID = "owner_uid_1";
const OWNER_1_EMAIL = "mukuriac1@gmail.com";
const OWNER_2_UID = "owner_uid_2";
const OWNER_2_EMAIL = "charlesmacharia9999@gmail.com";
const STAFF_ADMIN_UID = "staff_admin_uid";
const STAFF_ADMIN_EMAIL = "delegate_admin@gmail.com";
const OP_UID = "operator_uid_2";
const OP_EMAIL = "operator@gmail.com";
const VIEWER_UID = "viewer_uid_3";
const VIEWER_EMAIL = "viewer@gmail.com";
const PHONE_OOREDOO_UID = "phone_ooredoo_uid";
const PHONE_OOREDOO = "+97433123456";
const PHONE_VODAFONE_UID = "phone_vodafone_uid";
const PHONE_VODAFONE = "+97477123456";
const OUTSIDER_UID = "outsider_uid_4";
const OUTSIDER_EMAIL = "outsider@gmail.com";
const UNVERIFIED_UID = "unverified_uid_5";
const UNVERIFIED_EMAIL = "unverified@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

function futureDate(offsetMs = 60000) {
  return new Date(Date.now() + offsetMs);
}

function auditMeta(created, actor = OP_EMAIL) {
  return {
    createdAtMillis: created.getTime(),
    updatedAtMillis: Date.now(),
    updatedBy: actor,
    isDeleted: false,
    deletedBy: "",
    createdAt: created,
    updatedAt: created,
  };
}

function verifiedCtx(uid, email) {
  return testEnv
    .authenticatedContext(uid, { email, email_verified: true })
    .firestore();
}

function phoneCtx(uid, phoneNumber) {
  return testEnv
    .authenticatedContext(uid, { phone_number: phoneNumber })
    .firestore();
}

async function seedWorkspaceAndStaff() {
  const created = pastDate(20000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc(`workspaces/${WS_ID}`).set({
      workspaceId: WS_ID,
      name: "Masaken Mesaimeer Operations",
      ownerUid: OWNER_1_UID,
      createdAt: created,
      updatedAt: created,
    });
    await db.doc(`workspaces/${WS_ID}/allowedStaff/${OWNER_1_EMAIL}`).set({
      email: OWNER_1_EMAIL,
      role: "admin",
      note: "Primary Owner",
      addedBy: OWNER_1_UID,
      createdAt: created,
      updatedAt: created,
    });
    await db.doc(`workspaces/${WS_ID}/allowedStaff/${OWNER_2_EMAIL}`).set({
      email: OWNER_2_EMAIL,
      role: "admin",
      note: "Co-Owner",
      addedBy: OWNER_1_UID,
      createdAt: created,
      updatedAt: created,
    });
    await db.doc(`workspaces/${WS_ID}/allowedStaff/${STAFF_ADMIN_EMAIL}`).set({
      email: STAFF_ADMIN_EMAIL,
      role: "admin",
      note: "Ops Supervisor (non-owner)",
      addedBy: OWNER_1_UID,
      createdAt: created,
      updatedAt: created,
    });
    await db.doc(`workspaces/${WS_ID}/allowedStaff/${OP_EMAIL}`).set({
      email: OP_EMAIL,
      role: "operator",
      addedBy: OWNER_1_UID,
      createdAt: created,
      updatedAt: created,
    });
    await db.doc(`workspaces/${WS_ID}/allowedStaff/${VIEWER_EMAIL}`).set({
      email: VIEWER_EMAIL,
      role: "viewer",
      addedBy: OWNER_2_EMAIL,
      createdAt: created,
      updatedAt: created,
    });
    await db.doc(`workspaces/${WS_ID}/members/${OWNER_1_UID}`).set({
      uid: OWNER_1_UID,
      email: OWNER_1_EMAIL,
      displayName: "Charles M.",
      authProvider: "google",
      role: "admin",
      lastSignInAt: created,
      createdAt: created,
      updatedAt: created,
    });
    await db.doc(`workspaces/${WS_ID}/members/${OP_UID}`).set({
      uid: OP_UID,
      email: OP_EMAIL,
      displayName: "Operator",
      authProvider: "google",
      role: "operator",
      lastSignInAt: created,
      createdAt: created,
      updatedAt: created,
    });
    await db.doc(`workspaces/${WS_ID}/members/${VIEWER_UID}`).set({
      uid: VIEWER_UID,
      email: VIEWER_EMAIL,
      displayName: "Viewer",
      authProvider: "email_link",
      role: "viewer",
      lastSignInAt: created,
      createdAt: created,
      updatedAt: created,
    });
  });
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

test("Unauthenticated and unverified email users are denied across workspace", async () => {
  await seedWorkspaceAndStaff();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const unverifiedDb = testEnv
    .authenticatedContext(UNVERIFIED_UID, {
      email: UNVERIFIED_EMAIL,
      email_verified: false,
    })
    .firestore();

  await assertFails(unauthDb.collection(`workspaces/${WS_ID}/keys`).get());
  await assertFails(unverifiedDb.collection(`workspaces/${WS_ID}/keys`).get());
  await assertFails(unverifiedDb.doc(`workspaces/${WS_ID}/visitorDays/2026-11-28`).get());
});

test("First workspace bootstrap: ONLY owners can bootstrap workspace, outsiders rejected", async () => {
  const outsiderDb = verifiedCtx(OUTSIDER_UID, OUTSIDER_EMAIL);
  const created = pastDate(10000);

  // Outsider cannot create workspace even on clean database
  await assertFails(
    outsiderDb.doc(`workspaces/${WS_ID}`).set({
      workspaceId: WS_ID,
      name: "Hijack",
      ownerUid: OUTSIDER_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owner 1 bootstraps workspace + both owners
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}`).set({
      workspaceId: WS_ID,
      name: "Masaken Mesaimeer Operations",
      ownerUid: OWNER_1_UID,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}/allowedStaff/${OWNER_1_EMAIL}`).set({
      email: OWNER_1_EMAIL,
      role: "admin",
      addedBy: OWNER_1_UID,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}/members/${OWNER_1_UID}`).set({
      uid: OWNER_1_UID,
      email: OWNER_1_EMAIL,
      displayName: "Owner 1",
      authProvider: "google",
      role: "admin",
      lastSignInAt: created,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Non-allowlisted outsider still cannot join
  await assertFails(
    outsiderDb.doc(`workspaces/${WS_ID}/members/${OUTSIDER_UID}`).set({
      uid: OUTSIDER_UID,
      email: OUTSIDER_EMAIL,
      displayName: "Outsider",
      authProvider: "google",
      role: "operator",
      lastSignInAt: created,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(outsiderDb.collection(`workspaces/${WS_ID}/keys`).get());
});

test("Two-Owner Exclusivity: ONLY mukuriac1@gmail.com and charlesmacharia9999@gmail.com manage allowlists", async () => {
  await seedWorkspaceAndStaff();
  const owner2Db = verifiedCtx(OWNER_2_UID, OWNER_2_EMAIL);
  const staffAdminDb = verifiedCtx(STAFF_ADMIN_UID, STAFF_ADMIN_EMAIL);
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const created = pastDate(10000);

  // Owner 2 can add Gmail staff, suspend, and remove non-owners
  await assertSucceeds(
    owner2Db.doc(`workspaces/${WS_ID}/allowedStaff/guest_staff@gmail.com`).set({
      email: "guest_staff@gmail.com",
      role: "operator",
      note: "Reception",
      addedBy: OWNER_2_EMAIL,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    owner2Db.doc(`workspaces/${WS_ID}/allowedStaff/guest_staff@gmail.com`).update({
      role: "revoked",
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    owner2Db.doc(`workspaces/${WS_ID}/allowedStaff/guest_staff@gmail.com`).delete()
  );

  // Protected owners CANNOT be deleted or downgraded even by co-owner
  await assertFails(
    owner2Db.doc(`workspaces/${WS_ID}/allowedStaff/${OWNER_1_EMAIL}`).delete()
  );
  await assertFails(
    owner2Db.doc(`workspaces/${WS_ID}/allowedStaff/${OWNER_1_EMAIL}`).update({
      role: "viewer",
      updatedAt: pastDate(1000),
    })
  );

  // Non-owner admin and operators CANNOT list, add, modify, or remove allowlists
  await assertFails(staffAdminDb.collection(`workspaces/${WS_ID}/allowedStaff`).get());
  await assertFails(staffAdminDb.collection(`workspaces/${WS_ID}/members`).get());
  await assertFails(
    staffAdminDb.doc(`workspaces/${WS_ID}/allowedStaff/sneaky@gmail.com`).set({
      email: "sneaky@gmail.com",
      role: "operator",
      addedBy: STAFF_ADMIN_EMAIL,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/allowedStaff/sneaky2@gmail.com`).set({
      email: "sneaky2@gmail.com",
      role: "operator",
      addedBy: OP_EMAIL,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Phone-only tokens rejected; allowlisted Gmail onboarding and instant owner revocation work", async () => {
  await seedWorkspaceAndStaff();
  const created = pastDate(10000);
  const phoneOnlyDb = phoneCtx(PHONE_OOREDOO_UID, PHONE_OOREDOO);
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  const guestUid = "guest_gmail_uid";
  const guestEmail = "newstaff@gmail.com";
  const guestDb = verifiedCtx(guestUid, guestEmail);

  // Phone-only auth tokens are denied under Gmail-only policy
  await assertFails(phoneOnlyDb.collection(`workspaces/${WS_ID}/keys`).get());

  // Uninvited Gmail rejected
  await assertFails(guestDb.collection(`workspaces/${WS_ID}/keys`).get());

  // Owner adds Gmail -> staff can self-onboard and write ops entry
  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}/allowedStaff/${guestEmail}`).set({
      email: guestEmail,
      role: "operator",
      note: "Shift B",
      addedBy: OWNER_1_EMAIL,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    guestDb.doc(`workspaces/${WS_ID}/members/${guestUid}`).set({
      uid: guestUid,
      email: guestEmail,
      displayName: "New Staff",
      authProvider: "google",
      role: "operator",
      lastSignInAt: created,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    guestDb.doc(`workspaces/${WS_ID}/keys/1660`).set({
      si: 1660,
      dateOut: "2026-11-30",
      timeOut: "09:15",
      flatUnitLocation: "M-B04-12",
      keyCardType: "1 Key",
      purpose: "AC Check",
      issuedTo: "Technician",
      issuedBy: guestEmail,
      qidOrNote: "",
      dateIn: "",
      timeIn: "",
      returnedBy: "",
      remarks: "",
      status: "Key issued",
      ...auditMeta(created, guestEmail),
    })
  );

  // Owner suspends staff -> immediate synchronous loss of read & write
  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}/allowedStaff/${guestEmail}`).update({
      role: "revoked",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(guestDb.collection(`workspaces/${WS_ID}/keys`).get());
  await assertFails(
    guestDb.doc(`workspaces/${WS_ID}/keys/1660`).update({
      status: "Key returned",
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(400),
    })
  );
});

test("RBAC: viewer is read-only, operator cannot escalate role or hard-delete", async () => {
  await seedWorkspaceAndStaff();
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const viewerDb = verifiedCtx(VIEWER_UID, VIEWER_EMAIL);
  const created = pastDate(10000);

  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/keys/1645`).set({
      si: 1645,
      dateOut: "2026-11-26",
      timeOut: "15:10",
      flatUnitLocation: "M-B02-08",
      keyCardType: "Master Key",
      purpose: "Plumbing inspection",
      issuedTo: "Kamal",
      issuedBy: "Operator",
      qidOrNote: "",
      dateIn: "",
      timeIn: "",
      returnedBy: "",
      remarks: "",
      status: "Key issued",
      ...auditMeta(created),
    })
  );

  await assertSucceeds(viewerDb.doc(`workspaces/${WS_ID}/keys/1645`).get());
  await assertSucceeds(viewerDb.collection(`workspaces/${WS_ID}/keys`).get());

  await assertFails(
    viewerDb.doc(`workspaces/${WS_ID}/keys/1645`).update({
      status: "Key returned",
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );

  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/members/${OP_UID}`).update({
      role: "admin",
      updatedAt: pastDate(500),
    })
  );

  await assertFails(opDb.doc(`workspaces/${WS_ID}/keys/1645`).delete());
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  await assertFails(owner1Db.doc(`workspaces/${WS_ID}/keys/1645`).delete());
});

test("KeyRegister, SportsBookings, Reports, Dispatches and AuditLog immutability", async () => {
  await seedWorkspaceAndStaff();
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const created = pastDate(10000);

  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/keys/1646`).set({
      si: 1646,
      dateOut: "2026-11-28",
      timeOut: "10:35",
      flatUnitLocation: "M-A02-46",
      keyCardType: "3 Keys",
      purpose: "Move in",
      issuedTo: "T-0066198",
      issuedBy: "Mr. Shajith",
      qidOrNote: "T-0066198",
      dateIn: "",
      timeIn: "",
      returnedBy: "",
      remarks: "Move-in handover",
      status: "Key issued to tenant",
      ...auditMeta(created),
    })
  );
  // Non-owner operator CAN update operational details, CANNOT soft-delete
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/keys/1646`).update({
      remarks: "Handed over to client",
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/keys/1646`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OP_EMAIL,
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(1000),
    })
  );

  // Owner CAN soft-delete
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}/keys/1646`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OWNER_1_EMAIL,
      updatedBy: OWNER_1_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(800),
    })
  );

  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/keys/1646`).update({
      status: "Needs review",
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  // Blank or custom legacy Excel statuses awaiting review ARE allowed to sync verbatim
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/keys/1646`).update({
      status: "",
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/keys/1646`).update({
      status: "On Hold Security",
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  // Oversized status (> 80 chars) rejected
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/keys/1646`).update({
      status: "X".repeat(81),
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/keys/1646`).update({
      shadowField: "bad",
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/keys/1647`).set({
      si: 1647,
      dateOut: "2026-11-28",
      timeOut: "10:38",
      flatUnitLocation: "M-D18-41",
      keyCardType: "1 Key",
      purpose: "Refurbishment",
      issuedTo: "Faizan",
      qidOrNote: "",
      dateIn: "",
      timeIn: "",
      returnedBy: "",
      remarks: "",
      status: "Key issued",
      ...auditMeta(created),
      createdAt: futureDate(),
    })
  );

  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/sportsBookings/149`).set({
      sn: 149,
      sport: "FOOTBALL",
      date: "2026-11-28",
      time: "15:00-16:00",
      name: "MR. HAAZIM",
      unitDetails: "MM-F29-36",
      discount: "FREE",
      referenceNo: "9189-234841",
      durationPlayed: 1.0,
      remarks: "OKAY",
      attachmentCloudPath: "workspaces/masaken_mesaimeer_main/sports/149.jpg",
      ...auditMeta(created),
    })
  );

  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/reportDispatches/disp_mail`).set({
      id: "disp_mail",
      reportType: "WEEKLY",
      subject: "Weekly Ops Log",
      periodLabel: "21 Nov to 27 Nov 2026",
      recipientsTo: "pm@masaken.qa",
      recipientsCc: "",
      attachmentNames: "Report.xlsx",
      localPaths: "/data/user/0/app/files/Report.xlsx",
      driveStatus: "Pending",
      attachmentCloudPath: "workspaces/masaken_mesaimeer_main/reports/disp_mail.xlsx",
      dispatchChannel: "MAIL_APP_INTENT",
      sentAtMillis: Date.now(),
      ...auditMeta(created),
    })
  );

  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/auditLog/audit_1`).set({
      id: "audit_1",
      entityType: "KEY",
      entityKey: "1646",
      action: "CREATE",
      actorUid: OP_UID,
      actorLabel: OP_EMAIL,
      timestampMillis: Date.now(),
      oldValueJson: "",
      newValueJson: "{\"si\":1646}",
      summary: "Issued key SI 1646",
      createdAt: created,
    })
  );
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/auditLog/audit_1`).update({
      summary: "Tampered",
    })
  );
  await assertFails(opDb.doc(`workspaces/${WS_ID}/auditLog/audit_1`).delete());
});

test("Legacy /users/{uid} collections are read-only for migration", async () => {
  const created = pastDate(10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`users/${OP_UID}/keys/1634`).set({ si: 1634 });
  });
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  await assertSucceeds(opDb.collection(`users/${OP_UID}/keys`).get());
  await assertFails(
    opDb.doc(`users/${OP_UID}/keys/1635`).set({ si: 1635, createdAt: created })
  );
  await assertFails(opDb.doc(`users/${OP_UID}/keys/1634`).delete());
});

test("Non-owner staff cannot soft-delete visitors, maintenance, sports, or inspections", async () => {
  await seedWorkspaceAndStaff();
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const staffAdminDb = verifiedCtx(STAFF_ADMIN_UID, STAFF_ADMIN_EMAIL);
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  const created = pastDate(10000);

  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/visitorDays/2026-12-02`).set({
      dateIso: "2026-12-02",
      displayDate: "02/12/2026",
      monthKey: "2026-12",
      visitorCount: 5,
      viewingCount: 2,
      flatDetails: "M-A01-01",
      notes: "",
      ...auditMeta(created),
    })
  );
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/maintenanceRequests/50`).set({
      sn: 50,
      date: "2026-12-02",
      names: "Tariq",
      phoneNumber: "55551234",
      workOrderNumber: "WO-50",
      qidNumber: "",
      flatDetails: "M-A01-01",
      requestDetails: "AC leak",
      ...auditMeta(created),
    })
  );
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/sportsBookings/200`).set({
      sn: 200,
      sport: "PADEL",
      date: "2026-12-02",
      time: "18:00-19:00",
      name: "Samir",
      unitDetails: "M-B01-02",
      discount: "FREE",
      referenceNo: "123",
      durationPlayed: 1.0,
      remarks: "",
      attachmentCloudPath: "",
      ...auditMeta(created),
    })
  );
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/inspectionReports/insp_1`).set({
      id: "insp_1",
      buildingName: "Block A",
      inspectionDate: "2026-12-02",
      inspectorName: "Operator",
      itemCount: 3,
      summaryNote: "Clean",
      localFilePath: "",
      driveFileId: "",
      attachmentCloudPath: "",
      ...auditMeta(created),
    })
  );

  // Neither operator nor non-owner delegated admin can soft-delete operational records
  for (const path of [
    `workspaces/${WS_ID}/visitorDays/2026-12-02`,
    `workspaces/${WS_ID}/maintenanceRequests/50`,
    `workspaces/${WS_ID}/sportsBookings/200`,
    `workspaces/${WS_ID}/inspectionReports/insp_1`,
  ]) {
    await assertFails(
      opDb.doc(path).update({
        isDeleted: true,
        deletedAtMillis: Date.now(),
        deletedBy: OP_EMAIL,
        updatedAtMillis: Date.now(),
        updatedAt: pastDate(500),
      })
    );
    await assertFails(
      staffAdminDb.doc(path).update({
        isDeleted: true,
        deletedAtMillis: Date.now(),
        deletedBy: STAFF_ADMIN_EMAIL,
        updatedAtMillis: Date.now(),
        updatedAt: pastDate(500),
      })
    );
    await assertSucceeds(
      owner1Db.doc(path).update({
        isDeleted: true,
        deletedAtMillis: Date.now(),
        deletedBy: OWNER_1_EMAIL,
        updatedAtMillis: Date.now(),
        updatedAt: pastDate(400),
      })
    );
  }
});

test("driveSync/master hides master link from operators and viewers while enforcing uploader-only replace/delete", async () => {
  await seedWorkspaceAndStaff();
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  const owner2Db = verifiedCtx(OWNER_2_UID, OWNER_2_EMAIL);
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const viewerDb = verifiedCtx(VIEWER_UID, VIEWER_EMAIL);
  const created = pastDate(10000);

  const masterDoc = {
    folderId: "folder_123",
    folderName: "Masaken Mesaimeer Ops",
    masterFileId: "file_abc",
    masterFileName: "Masaken_Master.xlsx",
    webViewLink: "https://drive.google.com/file/d/file_abc/view",
    headRevisionId: "rev_1",
    driveModifiedTime: "2026-12-02T12:00:00Z",
    uploaderEmail: OWNER_1_EMAIL,
    rowFingerprint: "sha_1",
    autoMirrorEnabled: true,
    lastUpdatedByEmail: OWNER_1_EMAIL,
    lastUpdatedAtMillis: Date.now(),
    createdAt: created,
    updatedAt: created,
  };

  // Operator cannot create master link
  await assertFails(opDb.doc(`workspaces/${WS_ID}/driveSync/master`).set(masterDoc));
  // Wrong collection docId rejected
  await assertFails(owner1Db.doc(`workspaces/${WS_ID}/driveSync/other`).set(masterDoc));
  // Uploader owner creates master link
  await assertSucceeds(owner1Db.doc(`workspaces/${WS_ID}/driveSync/master`).set(masterDoc));
  // Primary owners can read master doc; operator and viewer are denied
  await assertSucceeds(owner1Db.doc(`workspaces/${WS_ID}/driveSync/master`).get());
  await assertSucceeds(owner2Db.doc(`workspaces/${WS_ID}/driveSync/master`).get());
  await assertFails(opDb.doc(`workspaces/${WS_ID}/driveSync/master`).get());
  await assertFails(viewerDb.doc(`workspaces/${WS_ID}/driveSync/master`).get());

  // Operator CANNOT update revision/fingerprint or modify master metadata
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/driveSync/master`).update({
      headRevisionId: "rev_2",
      driveModifiedTime: "2026-12-02T13:00:00Z",
      rowFingerprint: "sha_2",
      lastUpdatedByEmail: OP_EMAIL,
      lastUpdatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/driveSync/master`).update({
      masterFileId: "hijack_file",
      updatedAt: pastDate(400),
    })
  );
  // Co-owner CAN update mirror revision/fingerprint, but CANNOT replace masterFileId or delete
  await assertSucceeds(
    owner2Db.doc(`workspaces/${WS_ID}/driveSync/master`).update({
      headRevisionId: "rev_2",
      driveModifiedTime: "2026-12-02T13:00:00Z",
      rowFingerprint: "sha_2",
      lastUpdatedByEmail: OWNER_2_EMAIL,
      lastUpdatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    owner2Db.doc(`workspaces/${WS_ID}/driveSync/master`).update({
      masterFileId: "replaced_by_other",
      updatedAt: pastDate(400),
    })
  );
  await assertFails(opDb.doc(`workspaces/${WS_ID}/driveSync/master`).delete());
  await assertFails(owner2Db.doc(`workspaces/${WS_ID}/driveSync/master`).delete());

  // Original uploader owner CAN delete/unlink
  await assertSucceeds(owner1Db.doc(`workspaces/${WS_ID}/driveSync/master`).delete());
});

test("digestConfig/daily1900 locks settings to owners while operators can record lastSentDateIso", async () => {
  await seedWorkspaceAndStaff();
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const created = pastDate(10000);

  const digestDoc = {
    enabled: true,
    hourQatar: 19,
    minuteQatar: 0,
    recipientEmail: OWNER_1_EMAIL,
    includeXlsxAttachment: true,
    lastSentDateIso: "",
    lastSentAtMillis: 0,
    lastSummary: "",
    updatedByEmail: OWNER_1_EMAIL,
    createdAt: created,
    updatedAt: created,
  };

  await assertFails(opDb.doc(`workspaces/${WS_ID}/digestConfig/daily1900`).set(digestDoc));
  await assertSucceeds(owner1Db.doc(`workspaces/${WS_ID}/digestConfig/daily1900`).set(digestDoc));

  // Operator CAN record sent status for deduplication
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/digestConfig/daily1900`).update({
      lastSentDateIso: "2026-12-02",
      lastSentAtMillis: Date.now(),
      lastSummary: "5 changes",
      updatedByEmail: OP_EMAIL,
      updatedAt: pastDate(500),
    })
  );
  // Operator CANNOT alter recipientEmail or disable digest
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/digestConfig/daily1900`).update({
      recipientEmail: "attacker@gmail.com",
      updatedAt: pastDate(400),
    })
  );
  await assertFails(opDb.doc(`workspaces/${WS_ID}/digestConfig/daily1900`).delete());
});

test("Both owners (mixed-case Charlesmacharia9999 & Mukuriac1) retain admin access and can backfill legacy createdAt", async () => {
  await seedWorkspaceAndStaff();
  const created = pastDate(10000);

  // Simulate legacy allowedStaff and member docs missing createdAt for Charles
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc(`workspaces/${WS_ID}/allowedStaff/${OWNER_2_EMAIL}`).set({
      email: OWNER_2_EMAIL,
      role: "operator",
      note: "Legacy owner doc without createdAt",
      addedBy: OWNER_1_EMAIL,
      updatedAt: created,
    });
    await db.doc(`workspaces/${WS_ID}/members/${OWNER_2_UID}`).set({
      uid: OWNER_2_UID,
      email: "Charlesmacharia9999@gmail.com",
      displayName: "Charles",
      authProvider: "google",
      role: "admin",
      lastSignInAt: created,
      updatedAt: created,
    });
  });

  const charlesMixedDb = verifiedCtx(OWNER_2_UID, "Charlesmacharia9999@gmail.com");
  const mukuriaMixedDb = verifiedCtx(OWNER_1_UID, "Mukuriac1@gmail.com");
  const outsiderDb = verifiedCtx(OUTSIDER_UID, OUTSIDER_EMAIL);
  const unverifiedCharlesDb = testEnv
    .authenticatedContext(OWNER_2_UID, {
      email: "Charlesmacharia9999@gmail.com",
      email_verified: false,
    })
    .firestore();

  // Both mixed-case owners can read operational collections, upgrade role, and backfill missing createdAt
  await assertSucceeds(charlesMixedDb.collection(`workspaces/${WS_ID}/keys`).get());
  await assertSucceeds(mukuriaMixedDb.collection(`workspaces/${WS_ID}/keys`).get());
  await assertSucceeds(
    charlesMixedDb.doc(`workspaces/${WS_ID}/allowedStaff/${OWNER_2_EMAIL}`).update({
      email: OWNER_2_EMAIL,
      role: "admin",
      note: "Primary Owner",
      addedBy: OWNER_2_EMAIL,
      createdAt: created,
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    charlesMixedDb.doc(`workspaces/${WS_ID}/members/${OWNER_2_UID}`).update({
      email: OWNER_2_EMAIL,
      displayName: "Charles M.",
      authProvider: "google",
      role: "admin",
      lastSignInAt: pastDate(400),
      createdAt: created,
      updatedAt: pastDate(400),
    })
  );

  // Outsiders and unverified owner-spoof tokens are still denied
  await assertFails(outsiderDb.collection(`workspaces/${WS_ID}/keys`).get());
  await assertFails(unverifiedCharlesDb.collection(`workspaces/${WS_ID}/keys`).get());
});

test("Legacy keys missing createdAt/createdAtMillis/isDeleted or with extra fields can be canonically repaired via set()", async () => {
  await seedWorkspaceAndStaff();
  const created = pastDate(10000);

  // Seed legacy key doc 435 missing createdAt, createdAtMillis, isDeleted and containing deprecated fields
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`workspaces/${WS_ID}/keys/435`).set({
      si: 435,
      dateOut: "2026-11-26",
      timeOut: "08:30",
      flatUnitLocation: "M-B01-01",
      keyCardType: "1 Key",
      purpose: "Maintenance",
      issuedTo: "Technician",
      qidOrNote: "",
      dateIn: "2026-11-26",
      timeIn: "11:00",
      returnedBy: "Technician",
      remarks: "",
      status: "Key returned",
      updatedAtMillis: 0,
      updatedBy: "",
      deletedBy: "",
      updatedAt: created,
      needsReview: false,
      syncStatus: "PENDING",
    });
  });

  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);

  const canonicalKey435 = {
    si: 435,
    dateOut: "2026-11-26",
    timeOut: "08:30",
    flatUnitLocation: "M-B01-01",
    keyCardType: "1 Key",
    purpose: "Maintenance",
    issuedTo: "Technician",
    qidOrNote: "",
    dateIn: "2026-11-26",
    timeIn: "11:00",
    returnedBy: "Technician",
    remarks: "",
    status: "Key returned",
    createdAtMillis: 1733011200000,
    updatedAtMillis: Date.now(),
    updatedBy: OWNER_1_EMAIL,
    isDeleted: false,
    deletedBy: "",
    createdAt: created,
    updatedAt: pastDate(500),
  };

  // Non-owner CANNOT flip isDeleted=true when repairing a legacy doc without isDeleted
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/keys/435`).set({
      ...canonicalKey435,
      isDeleted: true,
      deletedBy: OP_EMAIL,
      deletedAtMillis: Date.now(),
    })
  );

  // Owner CAN canonically repair legacy doc 435 via set()
  await assertSucceeds(owner1Db.doc(`workspaces/${WS_ID}/keys/435`).set(canonicalKey435));

  // Once repaired, non-owner operator CAN update operational fields normally
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/keys/435`).update({
      remarks: "Verified by ops",
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(200),
    })
  );

  // Once createdAt exists on doc 435, changing createdAt fails
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/keys/435`).update({
      createdAt: pastDate(100),
      updatedAt: pastDate(100),
    })
  );
});

test("spareKeys enforces unitCode==docId, non-negative officeKeyCount, and owner-only soft delete", async () => {
  await seedWorkspaceAndStaff();
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const viewerDb = verifiedCtx(VIEWER_UID, VIEWER_EMAIL);
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  const created = pastDate(10000);

  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/spareKeys/M-A02-46`).set({
      unitCode: "M-A02-46",
      officeKeyCount: 4,
      lastMovementType: "MANUAL_ADJUST",
      lastKeyDelta: 4,
      notes: "Initial office spares",
      ...auditMeta(created),
    })
  );

  // Viewer can read, cannot write
  await assertSucceeds(viewerDb.collection(`workspaces/${WS_ID}/spareKeys`).get());
  await assertFails(
    viewerDb.doc(`workspaces/${WS_ID}/spareKeys/M-A02-46`).update({
      officeKeyCount: 2,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );

  // Negative officeKeyCount rejected
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/spareKeys/M-A02-46`).update({
      officeKeyCount: -1,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );

  // Operator can update count after Move-In
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/spareKeys/M-A02-46`).update({
      officeKeyCount: 1,
      lastMovementType: "MOVE_IN",
      lastKeyDelta: -3,
      lastRelatedKeySi: 1646,
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(400),
    })
  );

  // Non-owner cannot soft-delete; owner can
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/spareKeys/M-A02-46`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OP_EMAIL,
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(300),
    })
  );
  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}/spareKeys/M-A02-46`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OWNER_1_EMAIL,
      updatedBy: OWNER_1_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(200),
    })
  );
});

test("kahramaaAccounts enforces unitCode==docId, field lengths, viewer read-only, and owner-only soft delete", async () => {
  await seedWorkspaceAndStaff();
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const viewerDb = verifiedCtx(VIEWER_UID, VIEWER_EMAIL);
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  const created = pastDate(10000);

  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/kahramaaAccounts/M-A01-14`).set({
      unitCode: "M-A01-14",
      kahramaaNumber: "KM-987654",
      electricityMeterNumber: "EL-112233",
      waterMeterNumber: "WT-445566",
      accountHolderName: "Tariq Al Mansoor",
      status: "Active",
      notes: "Transferred on Move-In",
      ...auditMeta(created),
    })
  );

  // Viewer can read, cannot write
  await assertSucceeds(viewerDb.collection(`workspaces/${WS_ID}/kahramaaAccounts`).get());
  await assertFails(
    viewerDb.doc(`workspaces/${WS_ID}/kahramaaAccounts/M-A01-14`).update({
      status: "Vacant",
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );

  // Mismatched unitCode rejected
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/kahramaaAccounts/M-A01-15`).set({
      unitCode: "M-A01-99",
      kahramaaNumber: "KM-111",
      electricityMeterNumber: "",
      waterMeterNumber: "",
      accountHolderName: "",
      status: "Active",
      notes: "",
      ...auditMeta(created),
    })
  );

  // Operator can update meter details
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/kahramaaAccounts/M-A01-14`).update({
      waterMeterNumber: "WT-999000",
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(400),
    })
  );

  // Non-owner cannot soft-delete; owner can
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/kahramaaAccounts/M-A01-14`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OP_EMAIL,
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(300),
    })
  );
  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}/kahramaaAccounts/M-A01-14`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OWNER_1_EMAIL,
      updatedBy: OWNER_1_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(200),
    })
  );
});

test("kahramaaReadings & KAHRAMAA reportDispatches enforce validation, viewer read-only, and owner-only soft delete", async () => {
  await seedWorkspaceAndStaff();
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const viewerDb = verifiedCtx(VIEWER_UID, VIEWER_EMAIL);
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  const created = pastDate(10000);

  // KAHRAMAA dispatch allowed
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/reportDispatches/disp_km_1`).set({
      id: "disp_km_1",
      reportType: "KAHRAMAA",
      subject: "Kahramaa Meter Reading - Move Out - MM-D20-11 (3rd-DECEMBER-2026)",
      periodLabel: "3rd-DECEMBER-2026",
      recipientsTo: "pm@masaken.qa",
      recipientsCc: "",
      attachmentNames: "Kahramaa_M-D20-11_MOVE_OUT.pdf",
      localPaths: "/data/user/0/app/files/Kahramaa_M-D20-11_MOVE_OUT.pdf",
      driveStatus: "Local Archive",
      attachmentCloudPath: "",
      dispatchChannel: "GMAIL_API",
      sentAtMillis: Date.now(),
      ...auditMeta(created),
    })
  );

  // Operator creates Kahramaa Move-Out reading
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/kahramaaReadings/km_read_1`).set({
      id: "km_read_1",
      unitCode: "M-D20-11",
      page2UnitLabel: "MM-D20-11",
      clusterArea: "D",
      buildingNo: "M-D20",
      apartmentNo: "11",
      movementType: "MOVE_OUT",
      readingDateIso: "2026-12-03",
      readingDateOrdinal: "3rd-DECEMBER-2026",
      parentMeterNumber: "",
      electricMeterNumber: "1046462",
      electricReadingKwh: "00086091",
      waterMeterNumber: "967285",
      waterReadingM3: "00547.737",
      electricPhotoPath: "/data/user/0/app/files/elec.jpg",
      waterPhotoPath: "/data/user/0/app/files/water.jpg",
      electricPhotoCloudPath: "",
      waterPhotoCloudPath: "",
      pdfLocalPath: "/data/user/0/app/files/Kahramaa_M-D20-11.pdf",
      pdfCloudPath: "",
      representativeName: "MR. SHAJITH",
      notes: "",
      ...auditMeta(created),
    })
  );

  // Viewer can read, cannot write
  await assertSucceeds(viewerDb.collection(`workspaces/${WS_ID}/kahramaaReadings`).get());
  await assertFails(
    viewerDb.doc(`workspaces/${WS_ID}/kahramaaReadings/km_read_1`).update({
      electricReadingKwh: "00086099",
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );

  // Invalid movementType or mismatched docId rejected
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/kahramaaReadings/km_read_bad`).set({
      id: "km_read_bad",
      unitCode: "M-D20-11",
      page2UnitLabel: "MM-D20-11",
      clusterArea: "D",
      buildingNo: "M-D20",
      apartmentNo: "11",
      movementType: "TRANSFER",
      readingDateIso: "2026-12-03",
      readingDateOrdinal: "3rd-DECEMBER-2026",
      parentMeterNumber: "",
      electricMeterNumber: "1046462",
      electricReadingKwh: "00086091",
      waterMeterNumber: "967285",
      waterReadingM3: "00547.737",
      electricPhotoCloudPath: "",
      waterPhotoCloudPath: "",
      pdfCloudPath: "",
      representativeName: "MR. SHAJITH",
      notes: "",
      ...auditMeta(created),
    })
  );
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/kahramaaReadings/km_read_2`).set({
      id: "different_id",
      unitCode: "M-D20-11",
      page2UnitLabel: "MM-D20-11",
      clusterArea: "D",
      buildingNo: "M-D20",
      apartmentNo: "11",
      movementType: "MOVE_IN",
      readingDateIso: "2026-12-03",
      readingDateOrdinal: "3rd-DECEMBER-2026",
      parentMeterNumber: "",
      electricMeterNumber: "1046462",
      electricReadingKwh: "00086091",
      waterMeterNumber: "967285",
      waterReadingM3: "00547.737",
      electricPhotoCloudPath: "",
      waterPhotoCloudPath: "",
      pdfCloudPath: "",
      representativeName: "MR. SHAJITH",
      notes: "",
      ...auditMeta(created),
    })
  );

  // Operator can update reading details, cannot soft-delete or hard-delete
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/kahramaaReadings/km_read_1`).update({
      electricReadingKwh: "00086100",
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(400),
    })
  );
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/kahramaaReadings/km_read_1`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OP_EMAIL,
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(300),
    })
  );
  await assertFails(opDb.doc(`workspaces/${WS_ID}/kahramaaReadings/km_read_1`).delete());

  // Owner CAN soft-delete, still cannot hard-delete
  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}/kahramaaReadings/km_read_1`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OWNER_1_EMAIL,
      updatedBy: OWNER_1_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(200),
    })
  );
  await assertFails(owner1Db.doc(`workspaces/${WS_ID}/kahramaaReadings/km_read_1`).delete());
});

test("workOrders enforces validation, viewer read-only, operator sign-off updates, and owner-only soft delete", async () => {
  await seedWorkspaceAndStaff();
  const opDb = verifiedCtx(OP_UID, OP_EMAIL);
  const viewerDb = verifiedCtx(VIEWER_UID, VIEWER_EMAIL);
  const owner1Db = verifiedCtx(OWNER_1_UID, OWNER_1_EMAIL);
  const created = pastDate(10000);

  // Operator creates work order + optional workOrderNumber on linked key entry
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/workOrders/1`).set({
      sn: 1,
      workOrderNumber: "WO-501",
      requestDate: "2026-12-12",
      category: "Key Duplication",
      flatUnitLocation: "M-B12-01",
      tenantName: "Amina Al-Kuwari",
      phoneNumber: "55123456",
      qidNumber: "29012345678",
      description: "Duplicate main door key via Waseef landline request",
      requestedVia: "Waseef Landline",
      pmRepName: "MR. SHAJITH",
      pmSigned: true,
      pmSignedDate: "2026-12-12",
      tenantSigned: false,
      tenantSignedDate: "",
      handedToName: "MR. SANDEEP",
      handedOver: false,
      handedOverDate: "",
      remarks: "Waiting for tenant signature at PM office",
      ...auditMeta(created),
    })
  );

  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/keys/901`).set({
      si: 901,
      dateOut: "2026-12-12",
      timeOut: "09:15",
      flatUnitLocation: "M-B12-01",
      keyCardType: "1 Key",
      purpose: "Key duplication WO-501",
      issuedTo: "Amina",
      qidOrNote: "29012345678",
      dateIn: "",
      timeIn: "",
      returnedBy: "",
      remarks: "",
      status: "Key issued",
      workOrderNumber: "WO-501",
      ...auditMeta(created),
    })
  );

  // Viewer can read, cannot write
  await assertSucceeds(viewerDb.collection(`workspaces/${WS_ID}/workOrders`).get());
  await assertFails(
    viewerDb.doc(`workspaces/${WS_ID}/workOrders/1`).update({
      tenantSigned: true,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(500),
    })
  );

  // Mismatched SN rejected
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/workOrders/2`).set({
      sn: 99,
      workOrderNumber: "WO-502",
      requestDate: "2026-12-12",
      category: "Clubhouse Booking",
      flatUnitLocation: "M-A01-02",
      tenantName: "",
      phoneNumber: "",
      qidNumber: "",
      description: "Clubhouse booking",
      requestedVia: "Waseef Landline",
      pmRepName: "MR. RODEL",
      pmSigned: false,
      pmSignedDate: "",
      tenantSigned: false,
      tenantSignedDate: "",
      handedToName: "MR. SANDEEP",
      handedOver: false,
      handedOverDate: "",
      remarks: "",
      ...auditMeta(created),
    })
  );

  // Operator updates Tenant Sign & Handover to Mr. Sandeep
  await assertSucceeds(
    opDb.doc(`workspaces/${WS_ID}/workOrders/1`).update({
      tenantSigned: true,
      tenantSignedDate: "2026-12-12",
      handedOver: true,
      handedOverDate: "2026-12-12",
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(400),
    })
  );

  // Non-owner cannot soft-delete or hard-delete; owner can soft-delete
  await assertFails(
    opDb.doc(`workspaces/${WS_ID}/workOrders/1`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OP_EMAIL,
      updatedBy: OP_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(300),
    })
  );
  await assertFails(opDb.doc(`workspaces/${WS_ID}/workOrders/1`).delete());

  await assertSucceeds(
    owner1Db.doc(`workspaces/${WS_ID}/workOrders/1`).update({
      isDeleted: true,
      deletedAtMillis: Date.now(),
      deletedBy: OWNER_1_EMAIL,
      updatedBy: OWNER_1_EMAIL,
      updatedAtMillis: Date.now(),
      updatedAt: pastDate(200),
    })
  );
  await assertFails(owner1Db.doc(`workspaces/${WS_ID}/workOrders/1`).delete());
});


