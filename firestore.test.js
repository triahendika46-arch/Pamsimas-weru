const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const serverTimestamp = () => new Date(Date.now() - 1000);

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const SUPER_ADMIN_UID = "admin_hendika";
const SUPER_ADMIN_EMAIL = "hendikasachio@gmail.com";
const REGULAR_ADMIN_UID = "admin_biasa_uid";
const REGULAR_ADMIN_EMAIL = "petugas@weru.id";
const ALICE_UID = "alice_uid";
const ALICE_EMAIL = "alice@gmail.com";
const BOB_UID = "bob_uid";
const BOB_EMAIL = "bob@gmail.com";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function superAdminContext() {
  return testEnv.authenticatedContext(SUPER_ADMIN_UID, {
    email: SUPER_ADMIN_EMAIL,
    email_verified: true,
  });
}

function regularAdminContext() {
  return testEnv.authenticatedContext(REGULAR_ADMIN_UID, {
    email: REGULAR_ADMIN_EMAIL,
    email_verified: true,
  });
}

function aliceContext() {
  return testEnv.authenticatedContext(ALICE_UID, {
    email: ALICE_EMAIL,
    email_verified: true,
  });
}

function bobContext() {
  return testEnv.authenticatedContext(BOB_UID, {
    email: BOB_EMAIL,
    email_verified: true,
  });
}

function makeCustomer(overrides = {}) {
  return {
    nama: "Edi Inoma",
    noMeter: "P01",
    username: "p01",
    alamat: "Weru RT/RW 02/02",
    rtRw: "RT 02 / RW 02",
    golongan: "rumah_tangga",
    noHp: "08123456789",
    emailPelanggan: ALICE_EMAIL,
    ownerUid: ALICE_UID,
    aktif: true,
    meterTerakhir: 10,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    ...overrides,
  };
}

function makeReading(overrides = {}) {
  return {
    customerId: "P01",
    customerNama: "Edi Inoma",
    noMeter: "P01",
    customerOwnerUid: ALICE_UID,
    customerEmail: ALICE_EMAIL,
    periode: "2026-11",
    meterAwal: 10,
    meterAkhir: 15,
    pemakaian: 5,
    catatan: "Normal",
    dicatatOlehUid: SUPER_ADMIN_UID,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    ...overrides,
  };
}

function makeBill(overrides = {}) {
  const meterAwal = overrides.meterAwal ?? 10;
  const meterAkhir = overrides.meterAkhir ?? 15;
  const pemakaian = overrides.pemakaian ?? (meterAkhir - meterAwal);
  const tarifPerM3 = overrides.tarifPerM3 ?? 2000;
  const biayaPemakaian = overrides.biayaPemakaian ?? pemakaian * tarifPerM3;
  const biayaBeban = overrides.biayaBeban ?? 5000;
  const biayaTambahan = overrides.biayaTambahan ?? biayaBeban;
  const totalTagihan = overrides.totalTagihan ?? (biayaPemakaian + biayaBeban);
  return {
    customerId: "P01",
    customerNama: "Edi Inoma",
    noMeter: "P01",
    rtRw: "RT 02 / RW 02",
    alamat: "Weru RT/RW 02/02",
    customerOwnerUid: ALICE_UID,
    customerEmail: ALICE_EMAIL,
    readingId: "P01_2026-11",
    periode: "2026-11",
    meterAwal,
    meterAkhir,
    pemakaian,
    tarifPerM3,
    biayaPemakaian,
    biayaBeban,
    biayaTambahan,
    namaGolonganTarif: "Golongan 1 (1–7 m³)",
    totalTagihan,
    jumlahDibayar: 0,
    sisaTagihan: totalTagihan,
    jatuhTempo: "2026-11-15",
    status: "belum_bayar",
    metodePembayaran: "",
    namaPengirimTransfer: "",
    bankPengirim: "",
    catatanTransfer: "",
    proofImageBase64: "",
    alasanPenolakan: "",
    nomorKuitansi: "",
    diverifikasiOleh: "",
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    ...overrides,
  };
}

function makeSettings(overrides = {}) {
  return {
    namaAplikasi: "PAMSIMAS WERU MAJU",
    namaPengelola: "HENDIKA WP",
    tarifPerM3: 2000,
    biayaTambahan: 5000,
    biayaTambahanNolM3: 0,
    tariffTiers: [
      { namaGolongan: "Golongan 1", minM3: 1, maxM3: 7, tarifPerM3: 2000, biayaTambahan: 5000 },
      { namaGolongan: "Golongan 2", minM3: 8, maxM3: null, tarifPerM3: 2000, biayaTambahan: 0 },
    ],
    tanggalMulaiBerlakuTarif: "2026-01-01",
    tariffTiersBerikutnya: [],
    biayaTambahanNolM3Berikutnya: 0,
    tanggalBerikutnyaMulaiBerlaku: "",
    terapkanBiayaTambahanSemua: false,
    modeBiayaTambahan: "bertingkat",
    golonganTargetBiaya: [],
    batasPemakaianBeban: 8,
    periodeMulaiBerlaku: "2026-01",
    tarifBerikutnyaPerM3: 0,
    biayaTambahanBerikutnya: 0,
    modeBiayaTambahanBerikutnya: "",
    golonganTargetBerikutnya: [],
    periodeBerikutnyaMulaiBerlaku: "",
    riwayatTarif: [
      "TIERED|2026-01-01|0|Hendika WP|2026-01-01|Golongan 1~1~7~2000~5000;Golongan 2~8~*~2000~0",
    ],
    tanggalJatuhTempo: 15,
    saldoAwal: 0,
    namaBank: "Bank BRI",
    nomorRekening: "1234-5678",
    atasNama: "PAMSIMAS WERU MAJU",
    kontakAdmin: "081234567890",
    catatanPembayaran: "Sertakan nomor pelanggan.",
    lastBackupInfo: "",
    updatedAt: serverTimestamp(),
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

test("Unauthenticated user: cannot read any protected collection", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("customers").get());
  await assertFails(db.collection("meter_readings").get());
  await assertFails(db.collection("bills").get());
  await assertFails(db.collection("payments").get());
  await assertFails(db.collection("incomes").get());
  await assertFails(db.collection("expenses").get());
  await assertFails(db.collection("settings").doc("pamsimas").get());
});

test("Email spoofing test: unverified super admin email is rejected", async () => {
  const spoofDb = testEnv.authenticatedContext("spoof_uid", {
    email: SUPER_ADMIN_EMAIL,
    email_verified: false,
  }).firestore();
  await assertFails(spoofDb.collection("customers").doc("P01").set(makeCustomer()));
});

test("Admin Super: manages admins, tiered settings, expenses, customers, readings, and valid Rp2000+5000 bills", async () => {
  const db = superAdminContext().firestore();
  await assertSucceeds(
    db.collection("admins").doc(REGULAR_ADMIN_UID).set({
      uid: REGULAR_ADMIN_UID,
      username: "petugas1",
      email: REGULAR_ADMIN_EMAIL,
      nama: "Petugas Lapangan",
      noHp: "08123",
      alamat: "Dusun Weru",
      role: "admin",
      aktif: true,
      izinKelolaPelanggan: true,
      izinEditPelanggan: true,
      izinHapusPelanggan: false,
      izinCatatMeter: true,
      izinBuatTagihan: true,
      izinInputPembayaran: true,
      izinLaporan: true,
      izinKeuangan: false,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );
  await assertSucceeds(db.collection("settings").doc("pamsimas").set(makeSettings()));
  await assertSucceeds(db.collection("customers").doc("P01").set(makeCustomer()));
  await assertSucceeds(db.collection("meter_readings").doc("P01_2026-11").set(makeReading()));
  // 5 m3 * 2000 + 5000 = 15000
  await assertSucceeds(db.collection("bills").doc("P01_2026-11").set(makeBill()));
  await assertSucceeds(
    db.collection("expenses").doc("exp_1").set({
      kategori: "perawatan",
      nominal: 50000,
      tanggal: "2026-11-10",
      periode: "2026-11",
      keterangan: "Ganti kran utama",
      buktiBase64: "",
      dicatatOlehUid: SUPER_ADMIN_UID,
      dicatatOlehNama: "Hendika WP",
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );
});

test("RBAC: Regular Admin can manage customers & record meters/bills/payments but CANNOT modify settings, admins, or expenses", async () => {
  const superDb = superAdminContext().firestore();
  await assertSucceeds(
    superDb.collection("admins").doc(REGULAR_ADMIN_UID).set({
      uid: REGULAR_ADMIN_UID,
      username: "petugas1",
      email: REGULAR_ADMIN_EMAIL,
      nama: "Petugas Lapangan",
      role: "admin",
      aktif: true,
      izinKelolaPelanggan: true,
      izinEditPelanggan: true,
      izinHapusPelanggan: false,
      izinCatatMeter: true,
      izinBuatTagihan: true,
      izinInputPembayaran: true,
      izinLaporan: true,
      izinKeuangan: false,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );
  await assertSucceeds(superDb.collection("settings").doc("pamsimas").set(makeSettings()));
  await assertSucceeds(superDb.collection("customers").doc("P01").set(makeCustomer({ ownerUid: "", emailPelanggan: "" })));

  const regularDb = regularAdminContext().firestore();
  // Allowed: read settings, link customer, record meter reading, create bill
  await assertSucceeds(regularDb.collection("settings").doc("pamsimas").get());
  await assertSucceeds(
    regularDb.collection("customers").doc("P01").update({
      ownerUid: ALICE_UID,
      emailPelanggan: ALICE_EMAIL,
      updatedAt: serverTimestamp(),
    })
  );
  await assertSucceeds(regularDb.collection("meter_readings").doc("P01_2026-11").set(makeReading({ dicatatOlehUid: REGULAR_ADMIN_UID })));
  await assertSucceeds(regularDb.collection("bills").doc("P01_2026-11").set(makeBill()));

  // Blocked for Regular Admin: edit tariff settings, create admins, delete customer, read/write expenses
  await assertFails(regularDb.collection("settings").doc("pamsimas").set(makeSettings({ tarifPerM3: 2500 })));
  await assertFails(regularDb.collection("expenses").get());
  await assertFails(
    regularDb.collection("expenses").doc("exp_fail").set({
      kategori: "operasional",
      nominal: 10000,
      tanggal: "2026-11-10",
      periode: "2026-11",
      keterangan: "Coba akses",
      buktiBase64: "",
      dicatatOlehUid: REGULAR_ADMIN_UID,
      dicatatOlehNama: "Petugas",
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );
  await assertFails(regularDb.collection("customers").doc("P01").delete());
  await assertFails(
    regularDb.collection("admins").doc("fake_admin").set({
      uid: "fake_admin",
      email: "x@weru.id",
      nama: "Fake",
      role: "admin_super",
      createdAt: serverTimestamp(),
    })
  );
});

test("Deactivated Admin loses access immediately", async () => {
  const superDb = superAdminContext().firestore();
  await assertSucceeds(
    superDb.collection("admins").doc(REGULAR_ADMIN_UID).set({
      uid: REGULAR_ADMIN_UID,
      email: REGULAR_ADMIN_EMAIL,
      nama: "Petugas Nonaktif",
      role: "admin",
      aktif: false,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );
  await assertSucceeds(superDb.collection("customers").doc("P01").set(makeCustomer()));

  const deactivatedDb = regularAdminContext().firestore();
  await assertFails(deactivatedDb.collection("customers").doc("P01").get());
});

test("Bill math integrity: invalid biayaPemakaian or totalTagihan is rejected even for Super Admin", async () => {
  const db = superAdminContext().firestore();
  await assertSucceeds(db.collection("customers").doc("P01").set(makeCustomer()));
  await assertFails(
    db.collection("bills").doc("bill_bad").set(
      makeBill({
        pemakaian: 5,
        tarifPerM3: 2000,
        biayaPemakaian: 10000,
        biayaBeban: 5000,
        biayaTambahan: 5000,
        totalTagihan: 999999,
      })
    )
  );
});

test("Pelanggan isolation, self-registration request, and deactivated customer block", async () => {
  const adminDb = superAdminContext().firestore();
  await adminDb.collection("settings").doc("pamsimas").set(makeSettings());
  await adminDb.collection("customers").doc("P01").set(makeCustomer());
  await adminDb.collection("meter_readings").doc("P01_2026-11").set(makeReading());
  await adminDb.collection("bills").doc("P01_2026-11").set(makeBill());

  const bobDb = bobContext().firestore();
  await assertFails(bobDb.collection("customers").doc("P01").get());
  await assertFails(bobDb.collection("bills").where("customerOwnerUid", "==", ALICE_UID).get());
  await assertFails(bobDb.collection("settings").doc("pamsimas").set(makeSettings({ tarifPerM3: 500 })));

  // Self-registration request must start with status 'menunggu' and include username
  await assertSucceeds(
    bobDb.collection("customer_requests").doc(BOB_UID).set({
      uid: BOB_UID,
      email: BOB_EMAIL,
      nama: "Bob Weru",
      noMeter: "P02",
      username: "p02",
      alamat: "Dusun Weru",
      rtRw: "RT 02 / RW 02",
      noHp: "0812999",
      status: "menunggu",
      catatanAdmin: "",
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );
  // Cannot self-approve request
  await assertFails(
    bobDb.collection("customer_requests").doc(BOB_UID).update({
      status: "disetujui",
      updatedAt: serverTimestamp(),
    })
  );

  const aliceDb = aliceContext().firestore();
  await assertSucceeds(aliceDb.collection("settings").doc("pamsimas").get());
  await assertSucceeds(aliceDb.collection("customers").where("ownerUid", "==", ALICE_UID).get());
  await assertSucceeds(aliceDb.collection("bills").where("customerOwnerUid", "==", ALICE_UID).get());
  await assertSucceeds(
    aliceDb.collection("bills").doc("P01_2026-11").update({
      status: "menunggu_verifikasi",
      metodePembayaran: "transfer",
      namaPengirimTransfer: "Edi Inoma",
      bankPengirim: "BRI",
      catatanTransfer: "Sudah transfer",
      proofImageBase64: "ZHVtbXk=",
      alasanPenolakan: "",
      updatedAt: serverTimestamp(),
    })
  );
  await assertFails(
    aliceDb.collection("bills").doc("P01_2026-11").update({
      status: "lunas",
      nomorKuitansi: "KW-FAKE",
      updatedAt: serverTimestamp(),
    })
  );

  // Deactivated customer (users/{uid} with aktif: false) is blocked from bill writes & requests
  await adminDb.collection("users").doc(ALICE_UID).set({
    uid: ALICE_UID,
    username: "p01",
    email: ALICE_EMAIL,
    nama: "Edi Inoma",
    role: "pelanggan",
    customerId: "P01",
    noPelanggan: "P01",
    aktif: false,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  await assertFails(
    aliceDb.collection("bills").doc("P01_2026-11").update({
      status: "menunggu_verifikasi",
      metodePembayaran: "transfer",
      namaPengirimTransfer: "Edi Inoma",
      bankPengirim: "BRI",
      catatanTransfer: "Coba saat nonaktif",
      proofImageBase64: "ZHVtbXk=",
      alasanPenolakan: "",
      updatedAt: serverTimestamp(),
    })
  );
  await assertFails(
    aliceDb.collection("customer_requests").doc(ALICE_UID).set({
      uid: ALICE_UID,
      email: ALICE_EMAIL,
      nama: "Edi Inoma",
      noMeter: "P01",
      username: "p01",
      alamat: "Dusun Weru",
      rtRw: "RT 02 / RW 02",
      noHp: "08123",
      status: "menunggu",
      catatanAdmin: "",
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );
});
