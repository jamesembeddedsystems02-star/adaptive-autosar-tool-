// Copyright (c) AraConfig contributors. SPDX-License-Identifier: Apache-2.0
#ifndef ARA_CORE_RESULT_H_
#define ARA_CORE_RESULT_H_

#include <cstdlib>
#include <new>
#include <utility>

#include "ara/core/error_code.h"

namespace ara {
namespace core {

/// Value-or-error type (SWS Core Result). Accessing the wrong alternative
/// terminates the process, as no exceptions are used. Neither T nor E needs
/// to be default constructible.
template <typename T, typename E = ErrorCode>
class Result final {
 public:
  static Result FromValue(const T& value) { return Result(value); }
  static Result FromValue(T&& value) { return Result(std::move(value)); }
  static Result FromError(const E& error) { return Result(error); }

  Result(const T& value) : has_value_(true) { ::new (&storage_.value) T(value); }             // NOLINT
  Result(T&& value) : has_value_(true) { ::new (&storage_.value) T(std::move(value)); }      // NOLINT
  Result(const E& error) : has_value_(false) { ::new (&storage_.error) E(error); }           // NOLINT

  Result(const Result& other) : has_value_(other.has_value_) { CopyFrom(other); }
  Result(Result&& other) noexcept : has_value_(other.has_value_) { MoveFrom(std::move(other)); }
  Result& operator=(const Result& other) {
    if (this != &other) {
      Destroy();
      has_value_ = other.has_value_;
      CopyFrom(other);
    }
    return *this;
  }
  Result& operator=(Result&& other) noexcept {
    if (this != &other) {
      Destroy();
      has_value_ = other.has_value_;
      MoveFrom(std::move(other));
    }
    return *this;
  }
  ~Result() { Destroy(); }

  bool HasValue() const noexcept { return has_value_; }
  explicit operator bool() const noexcept { return has_value_; }

  const T& Value() const& {
    if (!has_value_) {
      std::abort();
    }
    return storage_.value;
  }
  T&& Value() && {
    if (!has_value_) {
      std::abort();
    }
    return std::move(storage_.value);
  }
  const E& Error() const& {
    if (has_value_) {
      std::abort();
    }
    return storage_.error;
  }
  template <typename U>
  T ValueOr(U&& alternative) const& {
    return has_value_ ? storage_.value : static_cast<T>(std::forward<U>(alternative));
  }

 private:
  union Storage {
    Storage() noexcept {}
    ~Storage() {}
    T value;
    E error;
  };

  void CopyFrom(const Result& other) {
    if (has_value_) {
      ::new (&storage_.value) T(other.storage_.value);
    } else {
      ::new (&storage_.error) E(other.storage_.error);
    }
  }
  void MoveFrom(Result&& other) noexcept {
    if (has_value_) {
      ::new (&storage_.value) T(std::move(other.storage_.value));
    } else {
      ::new (&storage_.error) E(std::move(other.storage_.error));
    }
  }
  void Destroy() noexcept {
    if (has_value_) {
      storage_.value.~T();
    } else {
      storage_.error.~E();
    }
  }

  bool has_value_;
  Storage storage_;
};

/// Specialisation for operations without a value.
template <typename E>
class Result<void, E> final {
 public:
  static Result FromValue() { return Result(); }
  static Result FromError(const E& error) { return Result(error); }

  Result() noexcept : has_value_(true) {}
  Result(const E& error) : has_value_(false) { ::new (&storage_.error) E(error); }  // NOLINT

  Result(const Result& other) : has_value_(other.has_value_) {
    if (!has_value_) {
      ::new (&storage_.error) E(other.storage_.error);
    }
  }
  Result& operator=(const Result& other) {
    if (this != &other) {
      Destroy();
      has_value_ = other.has_value_;
      if (!has_value_) {
        ::new (&storage_.error) E(other.storage_.error);
      }
    }
    return *this;
  }
  ~Result() { Destroy(); }

  bool HasValue() const noexcept { return has_value_; }
  explicit operator bool() const noexcept { return has_value_; }
  void Value() const {
    if (!has_value_) {
      std::abort();
    }
  }
  const E& Error() const& {
    if (has_value_) {
      std::abort();
    }
    return storage_.error;
  }

 private:
  union Storage {
    Storage() noexcept {}
    ~Storage() {}
    E error;
  };
  void Destroy() noexcept {
    if (!has_value_) {
      storage_.error.~E();
    }
  }

  bool has_value_;
  Storage storage_;
};

}  // namespace core
}  // namespace ara

#endif  // ARA_CORE_RESULT_H_
