// Copyright (c) AraConfig contributors. SPDX-License-Identifier: Apache-2.0
//
// SOME/IP wire format (AUTOSAR PRS_SOMEIP), C++14, no exceptions:
//  - payload serialization: big endian; bool as one byte 0/1; IEEE 754 floats;
//    strings with a 32-bit length field, UTF-8 BOM and terminating NUL;
//    dynamic arrays (Vector) with a 32-bit length field in bytes; fixed arrays
//    and structs without a length field; enums as their underlying type
//  - the 16-byte SOME/IP message header
//
// Deserialization is bounds checked and returns false on malformed input; it
// never reads outside the buffer. Generated types provide Serialize/Deserialize
// overloads in their own namespace (found by argument-dependent lookup).
#ifndef ARA_COM_SOMEIP_SERIALIZER_H_
#define ARA_COM_SOMEIP_SERIALIZER_H_

#include <array>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <limits>
#include <string>
#include <utility>
#include <vector>

namespace ara {
namespace com {
namespace someip {

/// Appends big-endian data to a byte buffer.
class Writer final {
 public:
  void U8(std::uint8_t v) { buf_.push_back(v); }
  void U16(std::uint16_t v) {
    U8(static_cast<std::uint8_t>(v >> 8U));
    U8(static_cast<std::uint8_t>(v & 0xFFU));
  }
  void U32(std::uint32_t v) {
    U16(static_cast<std::uint16_t>(v >> 16U));
    U16(static_cast<std::uint16_t>(v & 0xFFFFU));
  }
  void U64(std::uint64_t v) {
    U32(static_cast<std::uint32_t>(v >> 32U));
    U32(static_cast<std::uint32_t>(v & 0xFFFFFFFFU));
  }
  void Raw(const std::uint8_t* data, std::size_t n) { buf_.insert(buf_.end(), data, data + n); }

  /// Reserves a 32-bit length field; returns its offset for EndLength().
  std::size_t BeginLength() {
    const std::size_t at = buf_.size();
    U32(0U);
    return at;
  }
  /// Writes the number of bytes appended since BeginLength(at) into the field.
  void EndLength(std::size_t at) {
    const std::size_t len = buf_.size() - at - 4U;
    if (len > std::numeric_limits<std::uint32_t>::max()) {
      ok_ = false;
      return;
    }
    const auto l = static_cast<std::uint32_t>(len);
    buf_[at] = static_cast<std::uint8_t>(l >> 24U);
    buf_[at + 1U] = static_cast<std::uint8_t>((l >> 16U) & 0xFFU);
    buf_[at + 2U] = static_cast<std::uint8_t>((l >> 8U) & 0xFFU);
    buf_[at + 3U] = static_cast<std::uint8_t>(l & 0xFFU);
  }

  /// False when a length did not fit its field.
  bool Ok() const noexcept { return ok_; }
  std::size_t Size() const noexcept { return buf_.size(); }
  const std::vector<std::uint8_t>& Bytes() const noexcept { return buf_; }
  std::vector<std::uint8_t> Take() { return std::move(buf_); }

 private:
  std::vector<std::uint8_t> buf_;
  bool ok_{true};
};

/// Bounds-checked big-endian reader over a byte range it does not own.
class Reader final {
 public:
  Reader(const std::uint8_t* data, std::size_t size) noexcept : data_(data), size_(size) {}
  explicit Reader(const std::vector<std::uint8_t>& v) noexcept : data_(v.data()), size_(v.size()) {}

  std::size_t Remaining() const noexcept { return size_ - pos_; }
  bool AtEnd() const noexcept { return pos_ == size_; }

  bool U8(std::uint8_t& v) noexcept {
    if (Remaining() < 1U) {
      return false;
    }
    v = data_[pos_];
    ++pos_;
    return true;
  }
  bool U16(std::uint16_t& v) noexcept {
    std::uint8_t a{0U};
    std::uint8_t b{0U};
    if (!U8(a) || !U8(b)) {
      return false;
    }
    v = static_cast<std::uint16_t>((static_cast<std::uint32_t>(a) << 8U) | b);
    return true;
  }
  bool U32(std::uint32_t& v) noexcept {
    std::uint16_t a{0U};
    std::uint16_t b{0U};
    if (Remaining() < 4U || !U16(a) || !U16(b)) {
      return false;
    }
    v = (static_cast<std::uint32_t>(a) << 16U) | b;
    return true;
  }
  bool U64(std::uint64_t& v) noexcept {
    std::uint32_t a{0U};
    std::uint32_t b{0U};
    if (Remaining() < 8U || !U32(a) || !U32(b)) {
      return false;
    }
    v = (static_cast<std::uint64_t>(a) << 32U) | b;
    return true;
  }
  /// Slices the next n bytes into out and advances past them.
  bool Sub(std::size_t n, Reader& out) noexcept {
    if (Remaining() < n) {
      return false;
    }
    out = Reader(data_ + pos_, n);
    pos_ += n;
    return true;
  }
  const std::uint8_t* Current() const noexcept { return data_ + pos_; }

 private:
  const std::uint8_t* data_;
  std::size_t size_;
  std::size_t pos_{0U};
};

// ------------------------------------------------------------------ fundamental types
inline void Serialize(Writer& w, bool v) { w.U8(v ? 1U : 0U); }
inline void Serialize(Writer& w, std::uint8_t v) { w.U8(v); }
inline void Serialize(Writer& w, std::uint16_t v) { w.U16(v); }
inline void Serialize(Writer& w, std::uint32_t v) { w.U32(v); }
inline void Serialize(Writer& w, std::uint64_t v) { w.U64(v); }
inline void Serialize(Writer& w, std::int8_t v) { w.U8(static_cast<std::uint8_t>(v)); }
inline void Serialize(Writer& w, std::int16_t v) { w.U16(static_cast<std::uint16_t>(v)); }
inline void Serialize(Writer& w, std::int32_t v) { w.U32(static_cast<std::uint32_t>(v)); }
inline void Serialize(Writer& w, std::int64_t v) { w.U64(static_cast<std::uint64_t>(v)); }
inline void Serialize(Writer& w, float v) {
  std::uint32_t bits{0U};
  static_assert(sizeof(bits) == sizeof(v), "float must be 32 bit");
  std::memcpy(&bits, &v, sizeof(bits));
  w.U32(bits);
}
inline void Serialize(Writer& w, double v) {
  std::uint64_t bits{0U};
  static_assert(sizeof(bits) == sizeof(v), "double must be 64 bit");
  std::memcpy(&bits, &v, sizeof(bits));
  w.U64(bits);
}
/// UTF-8 string: length field (bytes incl. BOM and NUL), BOM EF BB BF, text, NUL.
inline void Serialize(Writer& w, const std::string& v) {
  const std::size_t at = w.BeginLength();
  w.U8(0xEFU);
  w.U8(0xBBU);
  w.U8(0xBFU);
  w.Raw(reinterpret_cast<const std::uint8_t*>(v.data()), v.size());  // NOLINT(cppcoreguidelines-pro-type-reinterpret-cast)
  w.U8(0U);
  w.EndLength(at);
}

/// A bool other than 0 or 1 is malformed.
inline bool Deserialize(Reader& r, bool& v) noexcept {
  std::uint8_t b{0U};
  if (!r.U8(b) || (b > 1U)) {
    return false;
  }
  v = (b == 1U);
  return true;
}
inline bool Deserialize(Reader& r, std::uint8_t& v) noexcept { return r.U8(v); }
inline bool Deserialize(Reader& r, std::uint16_t& v) noexcept { return r.U16(v); }
inline bool Deserialize(Reader& r, std::uint32_t& v) noexcept { return r.U32(v); }
inline bool Deserialize(Reader& r, std::uint64_t& v) noexcept { return r.U64(v); }
inline bool Deserialize(Reader& r, std::int8_t& v) noexcept {
  std::uint8_t u{0U};
  if (!r.U8(u)) {
    return false;
  }
  v = static_cast<std::int8_t>(u);
  return true;
}
inline bool Deserialize(Reader& r, std::int16_t& v) noexcept {
  std::uint16_t u{0U};
  if (!r.U16(u)) {
    return false;
  }
  v = static_cast<std::int16_t>(u);
  return true;
}
inline bool Deserialize(Reader& r, std::int32_t& v) noexcept {
  std::uint32_t u{0U};
  if (!r.U32(u)) {
    return false;
  }
  v = static_cast<std::int32_t>(u);
  return true;
}
inline bool Deserialize(Reader& r, std::int64_t& v) noexcept {
  std::uint64_t u{0U};
  if (!r.U64(u)) {
    return false;
  }
  v = static_cast<std::int64_t>(u);
  return true;
}
inline bool Deserialize(Reader& r, float& v) noexcept {
  std::uint32_t bits{0U};
  if (!r.U32(bits)) {
    return false;
  }
  std::memcpy(&v, &bits, sizeof(v));
  return true;
}
inline bool Deserialize(Reader& r, double& v) noexcept {
  std::uint64_t bits{0U};
  if (!r.U64(bits)) {
    return false;
  }
  std::memcpy(&v, &bits, sizeof(v));
  return true;
}
/// Requires the BOM and the terminating NUL; the text itself must not contain NUL.
inline bool Deserialize(Reader& r, std::string& v) {
  std::uint32_t len{0U};
  Reader s(nullptr, 0U);
  if (!r.U32(len) || (len < 4U) || !r.Sub(len, s)) {
    return false;
  }
  const std::uint8_t* p = s.Current();
  if ((p[0] != 0xEFU) || (p[1] != 0xBBU) || (p[2] != 0xBFU) || (p[len - 1U] != 0U)) {
    return false;
  }
  const std::size_t n = len - 4U;
  if (std::memchr(p + 3, 0, n) != nullptr) {
    return false;
  }
  v.assign(reinterpret_cast<const char*>(p + 3), n);  // NOLINT(cppcoreguidelines-pro-type-reinterpret-cast)
  return true;
}

// ------------------------------------------------------------------ containers
template <typename T>
void Serialize(Writer& w, const std::vector<T>& v);
template <typename T, std::size_t N>
void Serialize(Writer& w, const std::array<T, N>& v);
template <typename T>
bool Deserialize(Reader& r, std::vector<T>& v);
template <typename T, std::size_t N>
bool Deserialize(Reader& r, std::array<T, N>& v);

/// Dynamic array: 32-bit length field in bytes, then the elements.
template <typename T>
void Serialize(Writer& w, const std::vector<T>& v) {
  const std::size_t at = w.BeginLength();
  for (const auto& e : v) {
    Serialize(w, e);
  }
  w.EndLength(at);
}

/// Fixed array: the elements only.
template <typename T, std::size_t N>
void Serialize(Writer& w, const std::array<T, N>& v) {
  for (const auto& e : v) {
    Serialize(w, e);
  }
}

/// The elements must exactly fill the length; an element of zero size is malformed.
template <typename T>
bool Deserialize(Reader& r, std::vector<T>& v) {
  std::uint32_t len{0U};
  Reader s(nullptr, 0U);
  if (!r.U32(len) || !r.Sub(len, s)) {
    return false;
  }
  std::vector<T> out;
  while (!s.AtEnd()) {
    const std::size_t before = s.Remaining();
    T e{};
    if (!Deserialize(s, e) || (s.Remaining() == before)) {
      return false;
    }
    out.push_back(std::move(e));
  }
  v = std::move(out);
  return true;
}

template <typename T, std::size_t N>
bool Deserialize(Reader& r, std::array<T, N>& v) {
  for (auto& e : v) {
    if (!Deserialize(r, e)) {
      return false;
    }
  }
  return true;
}

/// Serializes one value into a new buffer.
template <typename T>
std::vector<std::uint8_t> ToBytes(const T& value) {
  Writer w;
  Serialize(w, value);
  return w.Take();
}

/// Deserializes a whole buffer into value; trailing bytes are malformed.
template <typename T>
bool FromBytes(const std::vector<std::uint8_t>& bytes, T& value) {
  Reader r(bytes);
  return Deserialize(r, value) && r.AtEnd();
}

// ------------------------------------------------------------------ message header
enum class MessageType : std::uint8_t {
  kRequest = 0x00U,
  kRequestNoReturn = 0x01U,
  kNotification = 0x02U,
  kResponse = 0x80U,
  kError = 0x81U,
};

enum class ReturnCode : std::uint8_t {
  kOk = 0x00U,
  kNotOk = 0x01U,
  kUnknownService = 0x02U,
  kUnknownMethod = 0x03U,
  kNotReady = 0x04U,
  kNotReachable = 0x05U,
  kTimeout = 0x06U,
  kWrongProtocolVersion = 0x07U,
  kWrongInterfaceVersion = 0x08U,
  kMalformedMessage = 0x09U,
  kWrongMessageType = 0x0AU,
};

constexpr std::uint8_t kProtocolVersion{0x01U};
constexpr std::size_t kHeaderSize{16U};

/// SOME/IP header. The length field is computed by EncodeMessage.
struct Header final {
  std::uint16_t service{0U};
  std::uint16_t method{0U};
  std::uint16_t client{0U};
  std::uint16_t session{0U};
  std::uint8_t interface_version{1U};
  MessageType type{MessageType::kRequest};
  ReturnCode code{ReturnCode::kOk};
};

/// Header followed by payload; length = 8 + payload size.
inline std::vector<std::uint8_t> EncodeMessage(const Header& h, const std::vector<std::uint8_t>& payload) {
  Writer w;
  w.U16(h.service);
  w.U16(h.method);
  w.U32(static_cast<std::uint32_t>(8U + payload.size()));
  w.U16(h.client);
  w.U16(h.session);
  w.U8(kProtocolVersion);
  w.U8(h.interface_version);
  w.U8(static_cast<std::uint8_t>(h.type));
  w.U8(static_cast<std::uint8_t>(h.code));
  w.Raw(payload.data(), payload.size());
  return w.Take();
}

enum class DecodeError : std::uint8_t { kOk, kTooShort, kBadLength, kWrongProtocolVersion, kBadMessageType };

/// Decodes one message from a datagram; payload refers into data.
inline DecodeError DecodeMessage(const std::uint8_t* data, std::size_t size, Header& h, Reader& payload) noexcept {
  Reader r(data, size);
  std::uint32_t length{0U};
  std::uint8_t pv{0U};
  std::uint8_t type{0U};
  std::uint8_t code{0U};
  if ((size < kHeaderSize) || !r.U16(h.service) || !r.U16(h.method) || !r.U32(length)) {
    return DecodeError::kTooShort;
  }
  if ((length < 8U) || (static_cast<std::size_t>(length) - 8U != size - kHeaderSize)) {
    return DecodeError::kBadLength;
  }
  if (!r.U16(h.client) || !r.U16(h.session) || !r.U8(pv) || !r.U8(h.interface_version) || !r.U8(type) ||
      !r.U8(code)) {
    return DecodeError::kTooShort;
  }
  if (pv != kProtocolVersion) {
    return DecodeError::kWrongProtocolVersion;
  }
  switch (static_cast<MessageType>(type)) {
    case MessageType::kRequest:
    case MessageType::kRequestNoReturn:
    case MessageType::kNotification:
    case MessageType::kResponse:
    case MessageType::kError:
      h.type = static_cast<MessageType>(type);
      break;
    default:
      return DecodeError::kBadMessageType;
  }
  h.code = static_cast<ReturnCode>(code);
  if (!r.Sub(r.Remaining(), payload)) {
    return DecodeError::kTooShort;
  }
  return DecodeError::kOk;
}

}  // namespace someip
}  // namespace com
}  // namespace ara

#endif  // ARA_COM_SOMEIP_SERIALIZER_H_
