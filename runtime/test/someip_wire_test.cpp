// Copyright (c) AraConfig contributors. SPDX-License-Identifier: Apache-2.0
// Byte-exact tests of the SOME/IP wire format (PRS_SOMEIP encoding rules).
#include <gtest/gtest.h>

#include <array>
#include <cstdint>
#include <string>
#include <vector>

#include "ara/com/someip/serializer.h"

namespace {

using Bytes = std::vector<std::uint8_t>;
namespace sip = ara::com::someip;

template <typename T>
Bytes Enc(const T& v) {
  return sip::ToBytes(v);
}

TEST(SomeipWire, IntegersAreBigEndian) {
  EXPECT_EQ(Enc(std::uint8_t{0xABU}), (Bytes{0xAB}));
  EXPECT_EQ(Enc(std::uint16_t{0x1234U}), (Bytes{0x12, 0x34}));
  EXPECT_EQ(Enc(std::uint32_t{0x01020304U}), (Bytes{0x01, 0x02, 0x03, 0x04}));
  EXPECT_EQ(Enc(std::uint64_t{0x0102030405060708ULL}), (Bytes{1, 2, 3, 4, 5, 6, 7, 8}));
  EXPECT_EQ(Enc(std::int8_t{-1}), (Bytes{0xFF}));
  EXPECT_EQ(Enc(std::int16_t{-2}), (Bytes{0xFF, 0xFE}));
  EXPECT_EQ(Enc(std::int32_t{-2}), (Bytes{0xFF, 0xFF, 0xFF, 0xFE}));
  EXPECT_EQ(Enc(std::int64_t{-1}), (Bytes(8U, 0xFFU)));
}

TEST(SomeipWire, BoolAndFloatEncoding) {
  EXPECT_EQ(Enc(true), (Bytes{0x01}));
  EXPECT_EQ(Enc(false), (Bytes{0x00}));
  EXPECT_EQ(Enc(1.0F), (Bytes{0x3F, 0x80, 0x00, 0x00}));
  EXPECT_EQ(Enc(-2.5), (Bytes{0xC0, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00}));
  bool b{false};
  EXPECT_FALSE(sip::FromBytes(Bytes{0x02}, b)) << "bool other than 0/1 is malformed";
}

TEST(SomeipWire, StringHasLengthBomAndTerminator) {
  EXPECT_EQ(Enc(std::string("ab")), (Bytes{0x00, 0x00, 0x00, 0x06, 0xEF, 0xBB, 0xBF, 'a', 'b', 0x00}));
  EXPECT_EQ(Enc(std::string()), (Bytes{0x00, 0x00, 0x00, 0x04, 0xEF, 0xBB, 0xBF, 0x00}));
  std::string s;
  ASSERT_TRUE(sip::FromBytes(Bytes{0, 0, 0, 6, 0xEF, 0xBB, 0xBF, 'h', 'i', 0}, s));
  EXPECT_EQ(s, "hi");
  EXPECT_FALSE(sip::FromBytes(Bytes{0, 0, 0, 5, 'h', 'i', 'x', 'y', 0}, s)) << "missing BOM";
  EXPECT_FALSE(sip::FromBytes(Bytes{0, 0, 0, 5, 0xEF, 0xBB, 0xBF, 'h', 'i'}, s)) << "missing NUL";
  EXPECT_FALSE(sip::FromBytes(Bytes{0, 0, 0, 6, 0xEF, 0xBB, 0xBF, 0, 'i', 0}, s)) << "embedded NUL";
  EXPECT_FALSE(sip::FromBytes(Bytes{0, 0, 0, 3, 0xEF, 0xBB, 0xBF}, s)) << "length below 4";
  EXPECT_FALSE(sip::FromBytes(Bytes{0, 0, 0x10, 0, 0xEF, 0xBB, 0xBF, 0}, s)) << "length beyond buffer";
}

TEST(SomeipWire, DynamicArrayHasByteLengthField) {
  EXPECT_EQ(Enc(std::vector<std::uint16_t>{1U, 2U}), (Bytes{0, 0, 0, 4, 0, 1, 0, 2}));
  EXPECT_EQ(Enc(std::vector<std::uint16_t>{}), (Bytes{0, 0, 0, 0}));
  EXPECT_EQ(Enc(std::vector<std::vector<std::uint8_t>>{{7U}, {}}),
            (Bytes{0, 0, 0, 9, 0, 0, 0, 1, 7, 0, 0, 0, 0}));
  std::vector<std::uint16_t> v;
  ASSERT_TRUE(sip::FromBytes(Bytes{0, 0, 0, 4, 0, 1, 0, 2}, v));
  EXPECT_EQ(v, (std::vector<std::uint16_t>{1U, 2U}));
  EXPECT_FALSE(sip::FromBytes(Bytes{0, 0, 0, 3, 0, 1, 0}, v)) << "length not a multiple of the element";
  EXPECT_FALSE(sip::FromBytes(Bytes{0xFF, 0xFF, 0xFF, 0xFF, 0, 1}, v)) << "huge length rejected, no allocation";
}

TEST(SomeipWire, FixedArrayHasNoLengthField) {
  EXPECT_EQ(Enc(std::array<std::uint8_t, 3U>{{1U, 2U, 3U}}), (Bytes{1, 2, 3}));
  std::array<std::uint16_t, 2U> a{};
  EXPECT_FALSE(sip::FromBytes(Bytes{0, 1, 0}, a));
}

TEST(SomeipWire, MessageHeaderLayout) {
  sip::Header h;
  h.service = 0x1101U;
  h.method = 0x8001U;
  h.client = 0x0001U;
  h.session = 0x0002U;
  h.interface_version = 1U;
  h.type = sip::MessageType::kNotification;
  const Bytes msg = sip::EncodeMessage(h, Bytes{0xAA, 0xBB});
  EXPECT_EQ(msg, (Bytes{0x11, 0x01, 0x80, 0x01, 0x00, 0x00, 0x00, 0x0A, 0x00, 0x01, 0x00, 0x02, 0x01, 0x01,
                        0x02, 0x00, 0xAA, 0xBB}));
  sip::Header d;
  sip::Reader payload(nullptr, 0U);
  ASSERT_EQ(sip::DecodeMessage(msg.data(), msg.size(), d, payload), sip::DecodeError::kOk);
  EXPECT_EQ(d.service, 0x1101U);
  EXPECT_EQ(d.method, 0x8001U);
  EXPECT_EQ(d.session, 0x0002U);
  EXPECT_EQ(d.type, sip::MessageType::kNotification);
  EXPECT_EQ(payload.Remaining(), 2U);
}

TEST(SomeipWire, MalformedHeadersAreRejected) {
  sip::Header h;
  const Bytes ok = sip::EncodeMessage(h, Bytes{1, 2, 3});
  sip::Header d;
  sip::Reader payload(nullptr, 0U);
  EXPECT_EQ(sip::DecodeMessage(ok.data(), 15U, d, payload), sip::DecodeError::kTooShort);
  Bytes bad_len = ok;
  bad_len[7] = 0x20U;
  EXPECT_EQ(sip::DecodeMessage(bad_len.data(), bad_len.size(), d, payload), sip::DecodeError::kBadLength);
  Bytes bad_pv = ok;
  bad_pv[12] = 0x02U;
  EXPECT_EQ(sip::DecodeMessage(bad_pv.data(), bad_pv.size(), d, payload), sip::DecodeError::kWrongProtocolVersion);
  Bytes bad_type = ok;
  bad_type[14] = 0x42U;
  EXPECT_EQ(sip::DecodeMessage(bad_type.data(), bad_type.size(), d, payload), sip::DecodeError::kBadMessageType);
}

}  // namespace
