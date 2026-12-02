const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const OWNER_UID = "owner_alice_123";
const CUSTOMER_UID = "customer_bob_456";
const OTHER_CUSTOMER_UID = "customer_carol_789";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastTime(msOffset = 1000) {
  return new Date(Date.now() - msOffset);
}

function validShopPayload(ownerId = OWNER_UID, acceptingQueue = true) {
  const now = pastTime(5000);
  return {
    ownerId,
    name: "KGN Hair Salon",
    category: "Salon & Grooming",
    description: "Walk-in haircuts and beard trims.",
    shortCode: "2569",
    averageWaitMinutesPerPerson: 15,
    acceptingQueue,
    workingDays: ["MON", "TUE", "WED", "THU", "FRI", "SAT"],
    openTime: "09:00 AM",
    closeTime: "08:00 PM",
    nextTicketNumber: 0,
    currentServingNumber: 0,
    activeWaitingCount: 0,
    createdAt: now,
    updatedAt: now,
  };
}

function validServicePayload(shopId = "shop_1", ownerId = OWNER_UID) {
  const now = pastTime(4000);
  return {
    shopId,
    shopOwnerId: ownerId,
    shopAcceptingQueue: true,
    name: "Classic Haircut",
    durationMinutes: 20,
    price: 25.0,
    description: "Standard wash and cut.",
    createdAt: now,
    updatedAt: now,
  };
}

function validTicketPayload(
  shopId = "shop_1",
  ownerId = OWNER_UID,
  customerUid = CUSTOMER_UID,
  ticketNumber = 1
) {
  const now = pastTime(3000);
  return {
    shopId,
    shopOwnerId: ownerId,
    customerUid,
    serviceId: "svc_1",
    serviceName: "Classic Haircut",
    customerName: "Bob",
    customerPhone: "+15550123",
    ticketNumber,
    status: "WAITING",
    estimatedWaitMinutes: 20,
    joinedAt: now,
    updatedAt: now,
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

  await assertFails(unauthDb.collection("shops").where("acceptingQueue", "==", true).get());
  await assertFails(unauthDb.collection("shops").doc("shop_1").set(validShopPayload()));
  await assertFails(unauthDb.collection("users").doc(OWNER_UID).get());
});

test("User session doc enforces strict self-ownership and timestamp bounds", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();
  const now = pastTime(2000);

  await assertSucceeds(
    customerDb.collection("users").doc(CUSTOMER_UID).set({
      userId: CUSTOMER_UID,
      activeShopId: "shop_1",
      activeTicketId: "ticket_1",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cross-user access denied
  await assertFails(ownerDb.collection("users").doc(CUSTOMER_UID).get());
  await assertFails(
    ownerDb.collection("users").doc(CUSTOMER_UID).update({
      activeShopId: "",
      activeTicketId: "",
      updatedAt: pastTime(500),
    })
  );

  // Owner self-update succeeds while immutable fields stay intact
  await assertSucceeds(
    customerDb.collection("users").doc(CUSTOMER_UID).update({
      activeShopId: "",
      activeTicketId: "",
      updatedAt: pastTime(500),
    })
  );

  // Reject future tampered timestamps
  await assertFails(
    customerDb.collection("users").doc(CUSTOMER_UID).update({
      activeShopId: "shop_2",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Shop creation, ownership isolation, and query alignment", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();

  // Valid shop creation succeeds
  await assertSucceeds(ownerDb.collection("shops").doc("shop_1").set(validShopPayload()));

  // Ghost @DocumentId field rejected
  await assertFails(
    ownerDb.collection("shops").doc("shop_ghost").set({
      ...validShopPayload(),
      id: "shop_ghost",
    })
  );

  // Identity spoofing rejected
  await assertFails(
    customerDb.collection("shops").doc("shop_spoof").set(validShopPayload(OWNER_UID))
  );

  // Non-accepting shop cannot be read by another customer
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_closed").set(validShopPayload(OWNER_UID, false))
  );
  await assertFails(customerDb.collection("shops").doc("shop_closed").get());

  // Customer filtered query (acceptingQueue == true) succeeds; unfiltered list fails
  await assertSucceeds(
    customerDb.collection("shops").where("acceptingQueue", "==", true).get()
  );
  await assertSucceeds(ownerDb.collection("shops").where("ownerId", "==", OWNER_UID).get());
  await assertFails(customerDb.collection("shops").get());

  // Customer cannot mutate shop metadata
  await assertFails(
    customerDb.collection("shops").doc("shop_1").update({
      name: "Hijacked Shop",
      updatedAt: pastTime(500),
    })
  );
});

test("Services subcollection enforces parent shop ownership and aligned queries", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();

  await assertSucceeds(ownerDb.collection("shops").doc("shop_1").set(validShopPayload()));
  await assertSucceeds(
    ownerDb
      .collection("shops")
      .doc("shop_1")
      .collection("services")
      .doc("svc_1")
      .set(validServicePayload("shop_1", OWNER_UID))
  );

  // Customer can list open services with aligned query
  await assertSucceeds(
    customerDb
      .collection("shops")
      .doc("shop_1")
      .collection("services")
      .where("shopAcceptingQueue", "==", true)
      .get()
  );

  // Unfiltered query denied
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("services").get()
  );

  // Customer cannot create or delete services
  await assertFails(
    customerDb
      .collection("shops")
      .doc("shop_1")
      .collection("services")
      .doc("svc_bad")
      .set(validServicePayload("shop_1", CUSTOMER_UID))
  );
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("services").doc("svc_1").delete()
  );

  // Shop owner can add additional services (with integer or decimal price) and delete services
  await assertSucceeds(
    ownerDb
      .collection("shops")
      .doc("shop_1")
      .collection("services")
      .doc("svc_2")
      .set({
        ...validServicePayload("shop_1", OWNER_UID),
        name: "Express Trim",
        price: 15,
      })
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_1").delete()
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_2").delete()
  );
});

test("Cross-device queue join, counter increment, ticket isolation, and terminal locking", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();
  const otherCustomerDb = testEnv.authenticatedContext(OTHER_CUSTOMER_UID).firestore();

  await assertSucceeds(ownerDb.collection("shops").doc("shop_1").set(validShopPayload()));

  // Customer joins queue: creates ticket + increments shop counters
  await assertSucceeds(
    customerDb
      .collection("shops")
      .doc("shop_1")
      .collection("tickets")
      .doc("ticket_1")
      .set(validTicketPayload("shop_1", OWNER_UID, CUSTOMER_UID, 1))
  );
  await assertSucceeds(
    customerDb.collection("shops").doc("shop_1").update({
      nextTicketNumber: 1,
      activeWaitingCount: 1,
      updatedAt: pastTime(500),
    })
  );

  // Customer cannot jump nextTicketNumber by +5
  await assertFails(
    customerDb.collection("shops").doc("shop_1").update({
      nextTicketNumber: 6,
      activeWaitingCount: 2,
      updatedAt: pastTime(500),
    })
  );

  // Another customer CANNOT read Bob's ticket (protects customerPhone PII!)
  await assertFails(
    otherCustomerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_1").get()
  );
  await assertFails(
    otherCustomerDb
      .collection("shops")
      .doc("shop_1")
      .collection("tickets")
      .where("customerUid", "==", CUSTOMER_UID)
      .get()
  );

  // Owner CAN list shop tickets using shopOwnerId filter & call next
  await assertSucceeds(
    ownerDb
      .collection("shops")
      .doc("shop_1")
      .collection("tickets")
      .where("shopOwnerId", "==", OWNER_UID)
      .get()
  );

  // Customer cannot self-promote ticket to SERVING
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_1").update({
      status: "SERVING",
      updatedAt: pastTime(500),
    })
  );

  // Owner updates ticket to SERVING then COMPLETED
  const serveTime = pastTime(400);
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_1").update({
      status: "SERVING",
      servingStartedAt: serveTime,
      updatedAt: serveTime,
    })
  );

  // Customer cannot cancel once already SERVING
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_1").update({
      status: "CANCELLED",
      updatedAt: pastTime(300),
    })
  );

  const completeTime = pastTime(200);
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_1").update({
      status: "COMPLETED",
      completedAt: completeTime,
      updatedAt: completeTime,
    })
  );

  // Terminal state locking: cannot modify COMPLETED ticket
  await assertFails(
    ownerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_1").update({
      status: "WAITING",
      updatedAt: pastTime(100),
    })
  );
});

test("Feedback requires valid completed/owned ticket and enforces owner-only shop view", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();
  const otherCustomerDb = testEnv.authenticatedContext(OTHER_CUSTOMER_UID).firestore();

  await assertSucceeds(ownerDb.collection("shops").doc("shop_1").set(validShopPayload()));
  await assertSucceeds(
    customerDb
      .collection("shops")
      .doc("shop_1")
      .collection("tickets")
      .doc("ticket_1")
      .set(validTicketPayload("shop_1", OWNER_UID, CUSTOMER_UID, 1))
  );

  // Customer who owns ticket_1 can submit feedback
  await assertSucceeds(
    customerDb.collection("shops").doc("shop_1").collection("feedbacks").doc("fb_1").set({
      shopId: "shop_1",
      shopOwnerId: OWNER_UID,
      customerUid: CUSTOMER_UID,
      ticketId: "ticket_1",
      customerName: "Bob",
      rating: 5,
      comment: "Fast and friendly!",
      createdAt: pastTime(200),
    })
  );

  // Unrelated customer cannot forge feedback for Bob's ticket
  await assertFails(
    otherCustomerDb.collection("shops").doc("shop_1").collection("feedbacks").doc("fb_2").set({
      shopId: "shop_1",
      shopOwnerId: OWNER_UID,
      customerUid: OTHER_CUSTOMER_UID,
      ticketId: "ticket_1",
      customerName: "Carol",
      rating: 1,
      comment: "Fake review",
      createdAt: pastTime(200),
    })
  );

  // Owner can list all shop feedbacks
  await assertSucceeds(
    ownerDb
      .collection("shops")
      .doc("shop_1")
      .collection("feedbacks")
      .where("shopOwnerId", "==", OWNER_UID)
      .get()
  );

  // Unfiltered query denied
  await assertFails(
    otherCustomerDb.collection("shops").doc("shop_1").collection("feedbacks").get()
  );
});

test("Shop owner can update working hours, toggle queue open/paused, and delete shop with child docs", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();

  await assertSucceeds(ownerDb.collection("shops").doc("shop_1").set(validShopPayload()));
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_1").set(
      validServicePayload("shop_1", OWNER_UID)
    )
  );
  await assertSucceeds(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_1").set(
      validTicketPayload("shop_1", OWNER_UID, CUSTOMER_UID, 1)
    )
  );
  await assertSucceeds(
    customerDb.collection("shops").doc("shop_1").collection("feedbacks").doc("fb_1").set({
      shopId: "shop_1",
      shopOwnerId: OWNER_UID,
      customerUid: CUSTOMER_UID,
      ticketId: "ticket_1",
      customerName: "Bob",
      rating: 5,
      comment: "Great",
      createdAt: pastTime(200),
    })
  );

  // Owner updates workingDays, openTime, closeTime, and pauses queue
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").update({
      workingDays: ["MON", "WED", "FRI"],
      openTime: "10:00 AM",
      closeTime: "06:30 PM",
      acceptingQueue: false,
      updatedAt: pastTime(150),
    })
  );

  // Invalid workingDays (> 7 entries) rejected
  await assertFails(
    ownerDb.collection("shops").doc("shop_1").update({
      workingDays: ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "EXTRA"],
      updatedAt: pastTime(100),
    })
  );

  // Customer cannot delete tickets, feedbacks, or shop
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_1").delete()
  );
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("feedbacks").doc("fb_1").delete()
  );
  await assertFails(customerDb.collection("shops").doc("shop_1").delete());

  // Owner deletes child documents cleanly and then deletes parent shop
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_1").delete()
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_1").delete()
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("feedbacks").doc("fb_1").delete()
  );
  await assertSucceeds(ownerDb.collection("shops").doc("shop_1").delete());
});

test("Tickets accept customerNote, totalQuantity, and totalPrice while owner can pause and resume shop", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();

  await assertSucceeds(ownerDb.collection("shops").doc("shop_1").set(validShopPayload()));
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_1").set(
      validServicePayload("shop_1", OWNER_UID)
    )
  );

  // Service with measurement unit (KG, LITRE) succeeds; invalid unit fails
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_kg").set({
      ...validServicePayload("shop_1", OWNER_UID),
      name: "Basmati Rice",
      unit: "KG",
      price: 120.0,
    })
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_litre").set({
      ...validServicePayload("shop_1", OWNER_UID),
      name: "Fresh Milk",
      unit: "LITRE",
      price: 64.0,
    })
  );
  await assertFails(
    ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_bad_unit").set({
      ...validServicePayload("shop_1", OWNER_UID),
      name: "Invalid Unit Item",
      unit: "TON",
    })
  );

  // Customer creates multi-item ticket with note, decimal weight/volume quantity, and totalPrice
  await assertSucceeds(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_food").set({
      ...validTicketPayload("shop_1", OWNER_UID, CUSTOMER_UID, 1),
      serviceName: "2.5 kg Basmati Rice, 1.25 L Fresh Milk",
      customerNote: "Less spicy please",
      totalQuantity: 3.75,
      totalPrice: 380.0,
    })
  );

  // Invalid quantity <= 0 rejected (both 0 and negative decimals)
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_bad_qty").set({
      ...validTicketPayload("shop_1", OWNER_UID, CUSTOMER_UID, 2),
      totalQuantity: 0,
    })
  );
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_neg_qty").set({
      ...validTicketPayload("shop_1", OWNER_UID, CUSTOMER_UID, 2),
      totalQuantity: -0.5,
    })
  );

  // Owner pauses shop (acceptingQueue: false) and immediately resumes it (acceptingQueue: true)
  const pauseBatch = ownerDb.batch();
  pauseBatch.update(ownerDb.collection("shops").doc("shop_1"), {
    acceptingQueue: false,
    updatedAt: pastTime(200),
  });
  pauseBatch.update(ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_1"), {
    shopAcceptingQueue: false,
    updatedAt: pastTime(200),
  });
  await assertSucceeds(pauseBatch.commit());

  const resumeBatch = ownerDb.batch();
  resumeBatch.update(ownerDb.collection("shops").doc("shop_1"), {
    acceptingQueue: true,
    updatedAt: pastTime(100),
  });
  resumeBatch.update(ownerDb.collection("shops").doc("shop_1").collection("services").doc("svc_1"), {
    shopAcceptingQueue: true,
    updatedAt: pastTime(100),
  });
  await assertSucceeds(resumeBatch.commit());
});

test("Tickets support owner-only payment confirmation and user quota prevents arbitrary inflation", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();

  await assertSucceeds(ownerDb.collection("shops").doc("shop_1").set(validShopPayload()));

  // Customer cannot create an already PAID ticket
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_prepaid").set({
      ...validTicketPayload("shop_1", OWNER_UID, CUSTOMER_UID, 1),
      paymentStatus: "PAID",
      paymentMethod: "UPI",
    })
  );

  // Customer creates valid UNPAID ticket
  await assertSucceeds(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_pay").set({
      ...validTicketPayload("shop_1", OWNER_UID, CUSTOMER_UID, 1),
      paymentStatus: "UNPAID",
      paymentMethod: "NONE",
      totalPrice: 35.0,
    })
  );

  // Customer cannot self-mark ticket as PAID
  await assertFails(
    customerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_pay").update({
      paymentStatus: "PAID",
      paymentMethod: "CASH",
      paidAt: pastTime(200),
      updatedAt: pastTime(200),
    })
  );

  // Shop owner marks ticket PAID via UPI (must include valid method)
  await assertFails(
    ownerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_pay").update({
      paymentStatus: "PAID",
      paymentMethod: "NONE",
      updatedAt: pastTime(200),
    })
  );
  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_1").collection("tickets").doc("ticket_pay").update({
      paymentStatus: "PAID",
      paymentMethod: "UPI",
      paidAt: pastTime(200),
      updatedAt: pastTime(200),
    })
  );

  // Owner initializes session with default 1-shop quota
  await assertSucceeds(
    ownerDb.collection("users").doc(OWNER_UID).set({
      userId: OWNER_UID,
      activeShopId: "",
      activeTicketId: "",
      maxShopsAllowed: 1,
      subscriptionActive: false,
      redeemedPurchaseTokens: [],
      createdAt: pastTime(1000),
      updatedAt: pastTime(1000),
    })
  );

  // Arbitrary quota inflation without a purchase token fails
  await assertFails(
    ownerDb.collection("users").doc(OWNER_UID).update({
      maxShopsAllowed: 10,
      updatedAt: pastTime(500),
    })
  );

  // Even with a token, quota cannot exceed 2 shops for the subscription
  await assertFails(
    ownerDb.collection("users").doc(OWNER_UID).update({
      maxShopsAllowed: 5,
      subscriptionActive: true,
      redeemedPurchaseTokens: ["sub_token_abcdefghij12345"],
      updatedAt: pastTime(450),
    })
  );

  // Valid subscription token activates 2 total shops
  await assertSucceeds(
    ownerDb.collection("users").doc(OWNER_UID).update({
      maxShopsAllowed: 2,
      subscriptionActive: true,
      redeemedPurchaseTokens: ["sub_token_abcdefghij12345"],
      updatedAt: pastTime(400),
    })
  );

  // Subscription expiry cleanly reverts quota to 1 shop
  await assertSucceeds(
    ownerDb.collection("users").doc(OWNER_UID).update({
      maxShopsAllowed: 1,
      subscriptionActive: false,
      updatedAt: pastTime(300),
    })
  );
});

test("Customer ticket history enforces self-ownership, validation, and sync updates", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();
  const otherCustomerDb = testEnv.authenticatedContext(OTHER_CUSTOMER_UID).firestore();
  const createdAt = pastTime(1000);

  const historyRef = customerDb
    .collection("users")
    .doc(CUSTOMER_UID)
    .collection("history")
    .doc("ticket_hist_1");

  // Customer creates own ticket history record with decimal weight/volume quantity
  await assertSucceeds(
    historyRef.set({
      userId: CUSTOMER_UID,
      shopId: "shop_1",
      shopName: "KGN Food Mart",
      shopShortCode: "2569",
      ticketId: "ticket_hist_1",
      ticketNumber: 1,
      customerName: "Bob",
      serviceName: "2.5 kg Basmati Rice, 1.25 L Milk",
      customerNote: "Quick pickup",
      totalQuantity: 3.75,
      totalPrice: 380.0,
      status: "WAITING",
      paymentStatus: "UNPAID",
      paymentMethod: "NONE",
      joinedAt: createdAt,
      updatedAt: createdAt,
    })
  );

  // History totalQuantity <= 0 rejected
  await assertFails(
    customerDb.collection("users").doc(CUSTOMER_UID).collection("history").doc("ticket_hist_zero").set({
      userId: CUSTOMER_UID,
      shopId: "shop_1",
      shopName: "KGN Food Mart",
      shopShortCode: "2569",
      ticketId: "ticket_hist_zero",
      ticketNumber: 9,
      customerName: "Bob",
      serviceName: "Basmati Rice",
      totalQuantity: 0,
      totalPrice: 0.0,
      status: "WAITING",
      paymentStatus: "UNPAID",
      paymentMethod: "NONE",
      joinedAt: createdAt,
      updatedAt: createdAt,
    })
  );

  // Another user or shop owner cannot read or mutate customer's private history
  await assertFails(
    otherCustomerDb
      .collection("users")
      .doc(CUSTOMER_UID)
      .collection("history")
      .doc("ticket_hist_1")
      .get()
  );
  await assertFails(
    ownerDb
      .collection("users")
      .doc(CUSTOMER_UID)
      .collection("history")
      .get()
  );

  // Cross-user history creation or ticketId mismatch rejected
  await assertFails(
    otherCustomerDb
      .collection("users")
      .doc(CUSTOMER_UID)
      .collection("history")
      .doc("ticket_hist_2")
      .set({
        userId: CUSTOMER_UID,
        shopId: "shop_1",
        shopName: "KGN Hair Salon",
        shopShortCode: "2569",
        ticketId: "ticket_hist_2",
        ticketNumber: 2,
        customerName: "Carol",
        serviceName: "Classic Haircut",
        status: "WAITING",
        paymentStatus: "UNPAID",
        paymentMethod: "NONE",
        joinedAt: createdAt,
        updatedAt: createdAt,
      })
  );

  // Sync update for status and payment succeeds
  await assertSucceeds(
    historyRef.update({
      status: "COMPLETED",
      paymentStatus: "PAID",
      paymentMethod: "UPI",
      updatedAt: pastTime(200),
    })
  );

  // Mutating immutable fields like totalPrice or ticketNumber fails
  await assertFails(
    historyRef.update({
      totalPrice: 0.0,
      updatedAt: pastTime(100),
    })
  );
});

test("Shop codes enforce 4-to-6 digit uniqueness reservations atomically linked to shops", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const otherOwnerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();
  const createdAt = pastTime(1000);

  // Squatting on a code without creating the matching shop doc fails (getAfter guard)
  await assertFails(
    ownerDb.collection("shopCodes").doc("4821").set({
      code: "4821",
      shopId: "shop_uncreated",
      ownerId: OWNER_UID,
      createdAt,
    })
  );

  // Atomic batch creating shop + 5-digit auto-expanded shopCode succeeds
  const batch5 = ownerDb.batch();
  batch5.set(ownerDb.collection("shops").doc("shop_5digit"), {
    ...validShopPayload(OWNER_UID, true),
    shortCode: "10482",
    createdAt,
    updatedAt: createdAt,
  });
  batch5.set(ownerDb.collection("shopCodes").doc("10482"), {
    code: "10482",
    shopId: "shop_5digit",
    ownerId: OWNER_UID,
    createdAt,
  });
  await assertSucceeds(batch5.commit());

  // Atomic batch creating shop + 6-digit auto-expanded shopCode succeeds
  const batch6 = ownerDb.batch();
  batch6.set(ownerDb.collection("shops").doc("shop_6digit"), {
    ...validShopPayload(OWNER_UID, true),
    shortCode: "104829",
    createdAt,
    updatedAt: createdAt,
  });
  batch6.set(ownerDb.collection("shopCodes").doc("104829"), {
    code: "104829",
    shopId: "shop_6digit",
    ownerId: OWNER_UID,
    createdAt,
  });
  await assertSucceeds(batch6.commit());

  // Signed-in user can look up a single reserved code, but cannot list all codes
  await assertSucceeds(otherOwnerDb.collection("shopCodes").doc("10482").get());
  await assertFails(otherOwnerDb.collection("shopCodes").get());

  // Another owner cannot overwrite or claim an already reserved code
  const collisionBatch = otherOwnerDb.batch();
  collisionBatch.set(otherOwnerDb.collection("shops").doc("shop_collision"), {
    ...validShopPayload(CUSTOMER_UID, true),
    shortCode: "10482",
    createdAt,
    updatedAt: createdAt,
  });
  collisionBatch.set(otherOwnerDb.collection("shopCodes").doc("10482"), {
    code: "10482",
    shopId: "shop_collision",
    ownerId: CUSTOMER_UID,
    createdAt,
  });
  await assertFails(collisionBatch.commit());

  // Non-owner cannot delete reserved code; owner can delete it when removing shop
  await assertFails(otherOwnerDb.collection("shopCodes").doc("10482").delete());
  await assertSucceeds(ownerDb.collection("shopCodes").doc("10482").delete());
});

test("Central wallet enforces per-user ownership, bounded earn/redeem/refund, and append-only ledger", async () => {
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();
  const otherCustomerDb = testEnv.authenticatedContext(OTHER_CUSTOMER_UID).firestore();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const walletRef = customerDb.collection("wallets").doc(CUSTOMER_UID);

  // Arbitrary massive initial balance (> 5000) rejected
  await assertFails(
    walletRef.set({
      userId: CUSTOMER_UID,
      coinBalance: 50000,
      lifetimeEarned: 50000,
      lifetimeRedeemed: 0,
      updatedAt: pastTime(2000),
    })
  );

  // Valid initial wallet earn (500 coins) succeeds
  await assertSucceeds(
    walletRef.set({
      userId: CUSTOMER_UID,
      coinBalance: 500,
      lifetimeEarned: 500,
      lifetimeRedeemed: 0,
      updatedAt: pastTime(1500),
    })
  );

  // Other user cannot read or mutate customer's wallet
  await assertFails(otherCustomerDb.collection("wallets").doc(CUSTOMER_UID).get());
  await assertFails(
    otherCustomerDb.collection("wallets").doc(CUSTOMER_UID).update({
      coinBalance: 400,
      lifetimeRedeemed: 100,
      updatedAt: pastTime(1000),
    })
  );

  // Unbounded earn > 5000 in a single write fails; valid +250 earn succeeds
  await assertFails(
    walletRef.update({
      coinBalance: 9000,
      lifetimeEarned: 9000,
      updatedAt: pastTime(1200),
    })
  );
  await assertSucceeds(
    walletRef.update({
      coinBalance: 750,
      lifetimeEarned: 750,
      updatedAt: pastTime(1100),
    })
  );

  // Atomic REDEEM (spending 200 coins): balance 750 -> 550, lifetimeRedeemed 0 -> 200
  await assertSucceeds(
    walletRef.update({
      coinBalance: 550,
      lifetimeRedeemed: 200,
      updatedAt: pastTime(900),
    })
  );

  // Negative balance or spoofing lifetimeEarned during redeem fails
  await assertFails(
    walletRef.update({
      coinBalance: -50,
      lifetimeRedeemed: 800,
      updatedAt: pastTime(850),
    })
  );
  await assertFails(
    walletRef.update({
      coinBalance: 500,
      lifetimeEarned: 1000,
      lifetimeRedeemed: 250,
      updatedAt: pastTime(850),
    })
  );

  // Atomic REFUND (cancelling waiting ticket): balance 550 -> 750, lifetimeRedeemed 200 -> 0
  await assertSucceeds(
    walletRef.update({
      coinBalance: 750,
      lifetimeRedeemed: 0,
      updatedAt: pastTime(700),
    })
  );

  // Wallet cannot be deleted
  await assertFails(walletRef.delete());

  // Append-only ledger transactions
  const txRef = walletRef.collection("transactions").doc("tx_redeem_1");
  await assertSucceeds(
    txRef.set({
      userId: CUSTOMER_UID,
      type: "REDEEM",
      amount: 200,
      sourceApp: "QueueMe",
      shopId: "shop_1",
      shopName: "Fresh Mart",
      ticketId: "ticket_1",
      note: "Discount applied at checkout",
      createdAt: pastTime(600),
    })
  );

  // Transactions cannot be modified, deleted, or spoofed by shop owner
  await assertFails(txRef.update({ amount: 1 }));
  await assertFails(txRef.delete());
  await assertFails(
    ownerDb.collection("wallets").doc(CUSTOMER_UID).collection("transactions").doc("tx_1").get()
  );
});

test("Shops support opt-in coin discount settings and tickets/history validate redeemed discounts", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUSTOMER_UID).firestore();
  const now = pastTime(1000);

  await assertSucceeds(
    ownerDb.collection("shops").doc("shop_coins").set({
      ...validShopPayload(OWNER_UID, true),
      acceptsCoinDiscount: true,
      maxCoinDiscountPercent: 20,
      coinsPerCurrencyUnit: 100,
    })
  );

  // Out-of-bounds maxCoinDiscountPercent (> 50 or < 5) rejected
  await assertFails(
    ownerDb.collection("shops").doc("shop_coins").update({
      maxCoinDiscountPercent: 75,
      updatedAt: pastTime(500),
    })
  );

  // Valid discounted ticket & history succeed
  await assertSucceeds(
    customerDb.collection("shops").doc("shop_coins").collection("tickets").doc("ticket_disc_1").set({
      ...validTicketPayload("shop_coins", OWNER_UID, CUSTOMER_UID, 1),
      originalPrice: 50.0,
      discountAmount: 10.0,
      totalPrice: 40.0,
      coinsRedeemed: 1000,
    })
  );

  await assertSucceeds(
    customerDb.collection("users").doc(CUSTOMER_UID).collection("history").doc("ticket_disc_1").set({
      userId: CUSTOMER_UID,
      shopId: "shop_coins",
      shopName: "KGN Hair Salon",
      shopShortCode: "2569",
      ticketId: "ticket_disc_1",
      ticketNumber: 1,
      customerName: "Bob",
      serviceName: "Classic Haircut",
      totalQuantity: 1.0,
      originalPrice: 50.0,
      discountAmount: 10.0,
      totalPrice: 40.0,
      coinsRedeemed: 1000,
      status: "WAITING",
      paymentStatus: "UNPAID",
      paymentMethod: "NONE",
      joinedAt: now,
      updatedAt: now,
    })
  );

  // Discount exceeding originalPrice rejected
  await assertFails(
    customerDb.collection("shops").doc("shop_coins").collection("tickets").doc("ticket_disc_bad").set({
      ...validTicketPayload("shop_coins", OWNER_UID, CUSTOMER_UID, 2),
      originalPrice: 20.0,
      discountAmount: 25.0,
      totalPrice: 0.0,
      coinsRedeemed: 2500,
    })
  );
});


