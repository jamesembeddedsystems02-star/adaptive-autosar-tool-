// Copyright (c) AraConfig contributors. SPDX-License-Identifier: Apache-2.0
//
// Minimal ara::core error handling (AUTOSAR SWS Core subset), C++14,
// written to the AUTOSAR C++14 coding guidelines: no exceptions, fixed
// width types, explicit constructors.
#ifndef ARA_CORE_ERROR_CODE_H_
#define ARA_CORE_ERROR_CODE_H_

#include <cstdint>

namespace ara {
namespace core {

using ErrorDomainIdType = std::uint64_t;
using CodeType = std::int32_t;

/// Error domain base class; one static instance per domain.
class ErrorDomain {
 public:
  constexpr explicit ErrorDomain(ErrorDomainIdType id) noexcept : id_(id) {}
  ErrorDomain(const ErrorDomain&) = delete;
  ErrorDomain& operator=(const ErrorDomain&) = delete;
  ErrorDomain(ErrorDomain&&) = delete;
  ErrorDomain& operator=(ErrorDomain&&) = delete;

  constexpr ErrorDomainIdType Id() const noexcept { return id_; }
  virtual const char* Name() const noexcept = 0;
  virtual const char* Message(CodeType code) const noexcept = 0;

 protected:
  ~ErrorDomain() = default;

 private:
  ErrorDomainIdType id_;
};

/// Value + domain pair describing an error.
class ErrorCode final {
 public:
  constexpr ErrorCode(CodeType value, const ErrorDomain& domain) noexcept : value_(value), domain_(&domain) {}

  constexpr CodeType Value() const noexcept { return value_; }
  constexpr const ErrorDomain& Domain() const noexcept { return *domain_; }
  const char* Message() const noexcept { return domain_->Message(value_); }

  friend bool operator==(const ErrorCode& lhs, const ErrorCode& rhs) noexcept {
    return (lhs.value_ == rhs.value_) && (lhs.domain_->Id() == rhs.domain_->Id());
  }
  friend bool operator!=(const ErrorCode& lhs, const ErrorCode& rhs) noexcept { return !(lhs == rhs); }

 private:
  CodeType value_;
  const ErrorDomain* domain_;
};

}  // namespace core
}  // namespace ara

#endif  // ARA_CORE_ERROR_CODE_H_
