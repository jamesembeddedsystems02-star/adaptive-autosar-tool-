// Copyright (c) AraConfig contributors. SPDX-License-Identifier: Apache-2.0
//
// ara::com API subset plus an in-process loopback binding.
//
// Generated proxies and skeletons only use the ara::com API surface
// (FindService, OfferService, events, methods, fields). The loopback binding
// connects them inside one process, which is what the generated unit tests
// and host simulation use. On the target, the same application code is built
// against the platform vendor's ara::com with its SOME/IP binding.
#ifndef ARA_COM_COM_H_
#define ARA_COM_COM_H_

#include <cstddef>
#include <cstdlib>
#include <cstdint>
#include <deque>
#include <functional>
#include <map>
#include <memory>
#include <mutex>
#include <utility>
#include <vector>

#include "ara/core/types.h"

namespace ara {
namespace com {

// ------------------------------------------------------------------ errors
enum class ComErrc : core::CodeType {
  kServiceNotAvailable = 1,
  kMaxSamplesReached = 2,
  kNetworkBindingFailure = 3,
  kFieldValueIsNotValid = 6,
  kSetHandlerNotSet = 7,
  kNotSubscribed = 10,
  kServiceAlreadyOffered = 20,
  kInstanceIdNotResolvable = 21,
  kMethodNotImplemented = 22,
};

class ComErrorDomain final : public core::ErrorDomain {
 public:
  constexpr ComErrorDomain() noexcept : core::ErrorDomain(0x8000000000001267ULL) {}
  const char* Name() const noexcept override { return "Com"; }
  const char* Message(core::CodeType code) const noexcept override {
    switch (static_cast<ComErrc>(code)) {
      case ComErrc::kServiceNotAvailable:
        return "Service not available";
      case ComErrc::kMaxSamplesReached:
        return "Maximum number of samples reached";
      case ComErrc::kNetworkBindingFailure:
        return "Network binding failure";
      case ComErrc::kFieldValueIsNotValid:
        return "Field value is not valid";
      case ComErrc::kSetHandlerNotSet:
        return "Set handler not set";
      case ComErrc::kNotSubscribed:
        return "Not subscribed";
      case ComErrc::kServiceAlreadyOffered:
        return "Service already offered";
      case ComErrc::kInstanceIdNotResolvable:
        return "Instance specifier not resolvable";
      case ComErrc::kMethodNotImplemented:
        return "Method not implemented";
      default:
        return "Unknown error";
    }
  }
};

inline const core::ErrorDomain& GetComDomain() noexcept {
  static const ComErrorDomain kDomain;
  return kDomain;
}

inline core::ErrorCode MakeErrorCode(ComErrc code) noexcept {
  return core::ErrorCode(static_cast<core::CodeType>(code), GetComDomain());
}

// ------------------------------------------------------------------ basic types
using ServiceId = std::uint16_t;
using InstanceId = std::uint16_t;
using ElementId = std::uint16_t;

class InstanceIdentifier final {
 public:
  explicit InstanceIdentifier(InstanceId id) noexcept : id_(id) {}
  InstanceId Value() const noexcept { return id_; }
  bool operator==(const InstanceIdentifier& o) const noexcept { return id_ == o.id_; }
  bool operator<(const InstanceIdentifier& o) const noexcept { return id_ < o.id_; }

 private:
  InstanceId id_;
};

enum class MethodCallProcessingMode : std::uint8_t { kPoll, kEvent, kEventSingleThread };
enum class SubscriptionState : std::uint8_t { kSubscribed, kNotSubscribed, kSubscriptionPending };

template <typename T>
using SampleAllocateePtr = std::unique_ptr<T>;
template <typename T>
using SamplePtr = std::shared_ptr<const T>;
template <typename T>
using ServiceHandleContainer = std::vector<T>;
using EventReceiveHandler = std::function<void()>;

/// Handle of an active StartFindService request.
class FindServiceHandle final {
 public:
  explicit FindServiceHandle(std::uint64_t id) noexcept : id_(id) {}
  std::uint64_t Value() const noexcept { return id_; }
  bool operator==(const FindServiceHandle& o) const noexcept { return id_ == o.id_; }

 private:
  std::uint64_t id_;
};

template <typename HandleType>
using FindServiceHandler = std::function<void(ServiceHandleContainer<HandleType>, FindServiceHandle)>;

// ------------------------------------------------------------------ loopback binding
namespace runtime {

/// What the active network binding can do. Applications and tests can check
/// this instead of assuming production behaviour.
struct BindingCapabilities final {
  const char* name;
  bool network;            ///< reaches other processes / machines
  bool service_discovery;  ///< SOME/IP-SD offer/find on the network
  bool serialization;      ///< SOME/IP payload serialization
  bool e2e;                ///< E2E protection computed and checked
  bool secure_channel;     ///< TLS/DTLS/SecOC/IPsec applied
};

/// The binding compiled into this runtime: in-process loopback only. It
/// connects proxies and skeletons inside one process for host tests and
/// simulation. It is not a SOME/IP implementation and gives no production
/// equivalence; E2E and secure-channel settings are not applied.
inline const BindingCapabilities& ActiveBinding() noexcept {
  static const BindingCapabilities kLoopback{"loopback", false, false, false, false, false};
  return kLoopback;
}

/// Offered service instance: event subscribers and method handlers.
class ServiceBinding final {
 public:
  using Sink = std::function<void(const std::shared_ptr<const void>&)>;

  ServiceBinding(ServiceId service, InstanceId instance, std::uint8_t major_version = 1U)
      : service_(service), instance_(instance), major_version_(major_version) {}

  ServiceId Service() const noexcept { return service_; }
  InstanceId Instance() const noexcept { return instance_; }
  std::uint8_t MajorVersion() const noexcept { return major_version_; }

  /// kPoll: incoming method calls are queued until ProcessNext().
  void SetPollMode(bool poll) {
    std::lock_guard<std::mutex> lock(mutex_);
    poll_ = poll;
  }
  bool PollMode() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return poll_;
  }
  /// Queues a call; cancel runs instead of call if the service stops first.
  void Enqueue(std::function<void()> call, std::function<void()> cancel) {
    std::lock_guard<std::mutex> lock(mutex_);
    pending_.emplace_back(std::move(call), std::move(cancel));
  }
  /// Executes the oldest queued call; false when none was pending.
  bool ProcessNext() {
    std::function<void()> call;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      if (pending_.empty()) {
        return false;
      }
      call = std::move(pending_.front().first);
      pending_.pop_front();
    }
    call();
    return true;
  }
  /// Fails every queued call (StopOfferService / skeleton destruction).
  void CancelPending() {
    std::deque<std::pair<std::function<void()>, std::function<void()>>> drained;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      drained.swap(pending_);
    }
    for (auto& c : drained) {
      if (c.second) {
        c.second();
      }
    }
  }

  bool IsOffered() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return offered_;
  }
  void SetOffered(bool offered) {
    std::lock_guard<std::mutex> lock(mutex_);
    offered_ = offered;
  }

  std::size_t Subscribe(ElementId event, Sink sink) {
    std::lock_guard<std::mutex> lock(mutex_);
    const std::size_t token = ++next_token_;
    sinks_[event][token] = std::move(sink);
    return token;
  }
  void Unsubscribe(ElementId event, std::size_t token) {
    std::lock_guard<std::mutex> lock(mutex_);
    sinks_[event].erase(token);
  }
  std::size_t SubscriberCount(ElementId event) const {
    std::lock_guard<std::mutex> lock(mutex_);
    const auto it = sinks_.find(event);
    return (it == sinks_.end()) ? 0U : it->second.size();
  }

  void Publish(ElementId event, const std::shared_ptr<const void>& sample) {
    std::vector<Sink> copy;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      if (!offered_) {
        return;
      }
      for (const auto& s : sinks_[event]) {
        copy.push_back(s.second);
      }
    }
    for (const auto& s : copy) {
      s(sample);
    }
  }

  void SetHandler(ElementId method, std::shared_ptr<void> handler) {
    std::lock_guard<std::mutex> lock(mutex_);
    handlers_[method] = std::move(handler);
  }
  std::shared_ptr<void> Handler(ElementId method) const {
    std::lock_guard<std::mutex> lock(mutex_);
    const auto it = handlers_.find(method);
    return (it == handlers_.end() || !offered_) ? nullptr : it->second;
  }

 private:
  const ServiceId service_;
  const InstanceId instance_;
  const std::uint8_t major_version_;
  mutable std::mutex mutex_;
  bool offered_{false};
  bool poll_{false};
  std::deque<std::pair<std::function<void()>, std::function<void()>>> pending_;
  std::size_t next_token_{0U};
  std::map<ElementId, std::map<std::size_t, Sink>> sinks_;
  std::map<ElementId, std::shared_ptr<void>> handlers_;
};

/// Process-wide registry of offered instances and instance-specifier mappings.
class Registry final {
 public:
  static Registry& Instance() {
    static Registry registry;
    return registry;
  }

  /// Called with the binding when the instance appears, with nullptr when it disappears,
  /// and with the id of the find request.
  using FindHandler = std::function<void(const std::shared_ptr<ServiceBinding>&, std::uint64_t)>;
  using Notification = std::pair<FindHandler, std::uint64_t>;

  core::Result<void> Offer(const std::shared_ptr<ServiceBinding>& binding) {
    std::vector<Notification> notify;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      const auto key = std::make_pair(binding->Service(), binding->Instance());
      const auto it = offered_.find(key);
      if (it != offered_.end() && !it->second.expired()) {
        const auto other = it->second.lock();
        if (other && other.get() != binding.get() && other->IsOffered()) {
          return core::Result<void>(MakeErrorCode(ComErrc::kServiceAlreadyOffered));
        }
      }
      offered_[key] = binding;
      binding->SetOffered(true);
      notify = Matching(binding->Service(), binding->Instance(), binding->MajorVersion());
    }
    for (const auto& n : notify) {
      n.first(binding, n.second);
    }
    return core::Result<void>();
  }

  void StopOffer(const std::shared_ptr<ServiceBinding>& binding) {
    std::vector<Notification> notify;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      const bool was_offered = binding->IsOffered();
      binding->SetOffered(false);
      const auto key = std::make_pair(binding->Service(), binding->Instance());
      const auto it = offered_.find(key);
      if ((it != offered_.end()) && (it->second.lock() == binding)) {
        offered_.erase(it);
      }
      if (was_offered) {
        notify = Matching(binding->Service(), binding->Instance(), binding->MajorVersion());
      }
    }
    for (const auto& n : notify) {
      n.first(nullptr, n.second);
    }
  }

  /// Finds an offered instance with a compatible (equal) major version.
  std::shared_ptr<ServiceBinding> Find(ServiceId service, InstanceId instance, std::uint8_t major_version) const {
    std::lock_guard<std::mutex> lock(mutex_);
    const auto it = offered_.find(std::make_pair(service, instance));
    if (it == offered_.end()) {
      return nullptr;
    }
    auto b = it->second.lock();
    return (b && b->IsOffered() && (b->MajorVersion() == major_version)) ? b : nullptr;
  }

  /// Registers a find request; the handler is called now (if available) and on every change.
  std::uint64_t StartFind(ServiceId service, InstanceId instance, std::uint8_t major_version, FindHandler handler) {
    std::shared_ptr<ServiceBinding> current;
    std::uint64_t id;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      id = ++next_find_id_;
      finds_[id] = FindRequest{service, instance, major_version, handler};
    }
    current = Find(service, instance, major_version);
    handler(current, id);
    return id;
  }

  void StopFind(std::uint64_t id) {
    std::lock_guard<std::mutex> lock(mutex_);
    finds_.erase(id);
  }

  /// Maps an instance specifier to an instance id (service instance manifest).
  void Map(const core::InstanceSpecifier& spec, InstanceId instance) {
    std::lock_guard<std::mutex> lock(mutex_);
    mapping_[spec.ToString()] = instance;
  }

  core::Result<InstanceIdentifier> Resolve(const core::InstanceSpecifier& spec) const {
    std::lock_guard<std::mutex> lock(mutex_);
    const auto it = mapping_.find(spec.ToString());
    if (it == mapping_.end()) {
      return core::Result<InstanceIdentifier>::FromError(MakeErrorCode(ComErrc::kInstanceIdNotResolvable));
    }
    return core::Result<InstanceIdentifier>(InstanceIdentifier(it->second));
  }

  /// Test support: forget all offers and mappings.
  void Reset() {
    std::lock_guard<std::mutex> lock(mutex_);
    offered_.clear();
    mapping_.clear();
    finds_.clear();
  }

 private:
  struct FindRequest {
    ServiceId service;
    InstanceId instance;
    std::uint8_t major_version;
    FindHandler handler;
  };

  Registry() = default;

  std::vector<Notification> Matching(ServiceId service, InstanceId instance, std::uint8_t major) const {
    std::vector<Notification> out;
    for (const auto& f : finds_) {
      if ((f.second.service == service) && (f.second.instance == instance) && (f.second.major_version == major)) {
        out.emplace_back(f.second.handler, f.first);
      }
    }
    return out;
  }

  mutable std::mutex mutex_;
  std::map<std::pair<ServiceId, InstanceId>, std::weak_ptr<ServiceBinding>> offered_;
  std::map<core::String, InstanceId> mapping_;
  std::map<std::uint64_t, FindRequest> finds_;
  std::uint64_t next_find_id_{0U};
};

/// Resolves an instance specifier for a skeleton constructor. As in the
/// ara::com specification, an unresolvable specifier is a violation and
/// terminates the process (no exceptions are used).
inline InstanceIdentifier ResolveOrAbort(const core::InstanceSpecifier& specifier) {
  const core::Result<InstanceIdentifier> id = Registry::Instance().Resolve(specifier);
  if (!id.HasValue()) {
    std::abort();
  }
  return id.Value();
}

// ------------------------------------------------------------------ skeleton side
template <typename T>
class SkeletonEvent final {
 public:
  SkeletonEvent(std::shared_ptr<ServiceBinding> binding, ElementId id) : binding_(std::move(binding)), id_(id) {}

  core::Result<void> Send(const T& data) {
    if (!binding_->IsOffered()) {
      return core::Result<void>(MakeErrorCode(ComErrc::kServiceNotAvailable));
    }
    binding_->Publish(id_, std::make_shared<const T>(data));
    return core::Result<void>();
  }
  core::Result<void> Send(SampleAllocateePtr<T> data) {
    if (!data) {
      return core::Result<void>(MakeErrorCode(ComErrc::kNetworkBindingFailure));
    }
    return Send(*data);
  }
  core::Result<SampleAllocateePtr<T>> Allocate() {
    return core::Result<SampleAllocateePtr<T>>(SampleAllocateePtr<T>(new T()));
  }

 private:
  std::shared_ptr<ServiceBinding> binding_;
  ElementId id_;
};

template <typename T>
class SkeletonField final {
 public:
  using SetHandler = std::function<core::Future<T>(const T&)>;
  using GetHandler = std::function<core::Future<T>()>;

  SkeletonField(std::shared_ptr<ServiceBinding> binding, ElementId getter, ElementId setter, ElementId notifier)
      : binding_(std::move(binding)), getter_(getter), setter_(setter), notifier_(notifier), state_(new State()) {
    std::shared_ptr<State> state = state_;
    if (getter_ != 0U) {
      binding_->SetHandler(getter_, std::make_shared<GetHandler>([state]() -> core::Future<T> {
                             std::lock_guard<std::mutex> lock(state->mutex);
                             if (state->get_handler) {
                               return state->get_handler();
                             }
                             return core::MakeReadyFuture<T>(state->value);
                           }));
    }
    if (setter_ != 0U) {
      // Weak: the handler is owned by the binding, a strong capture would be a reference cycle.
      std::weak_ptr<ServiceBinding> weak = binding_;
      const ElementId notifier_id = notifier_;
      binding_->SetHandler(setter_, std::make_shared<SetHandler>([state, weak, notifier_id](const T& v) -> core::Future<T> {
                             SetHandler handler;
                             {
                               std::lock_guard<std::mutex> lock(state->mutex);
                               handler = state->set_handler;
                             }
                             if (!handler) {
                               core::Promise<T> p;
                               p.SetError(MakeErrorCode(ComErrc::kSetHandlerNotSet));
                               return p.get_future();
                             }
                             core::Result<T> accepted = handler(v).GetResult();
                             if (accepted.HasValue()) {
                               {
                                 std::lock_guard<std::mutex> lock(state->mutex);
                                 state->value = accepted.Value();
                                 state->has_value = true;
                               }
                               const std::shared_ptr<ServiceBinding> b = weak.lock();
                               if ((notifier_id != 0U) && b) {
                                 b->Publish(notifier_id, std::make_shared<const T>(accepted.Value()));
                               }
                             }
                             core::Promise<T> p;
                             p.SetResult(accepted);
                             return p.get_future();
                           }));
    }
  }

  /// Sets the value and notifies subscribers.
  core::Result<void> Update(const T& data) {
    {
      std::lock_guard<std::mutex> lock(state_->mutex);
      state_->value = data;
      state_->has_value = true;
    }
    if ((notifier_ != 0U) && binding_->IsOffered()) {
      binding_->Publish(notifier_, std::make_shared<const T>(data));
    }
    return core::Result<void>();
  }
  core::Result<void> RegisterSetHandler(SetHandler handler) {
    std::lock_guard<std::mutex> lock(state_->mutex);
    state_->set_handler = std::move(handler);
    return core::Result<void>();
  }
  core::Result<void> RegisterGetHandler(GetHandler handler) {
    std::lock_guard<std::mutex> lock(state_->mutex);
    state_->get_handler = std::move(handler);
    return core::Result<void>();
  }
  /// A field with getter or notifier needs a value before OfferService.
  bool IsReadyForOffer() const {
    std::lock_guard<std::mutex> lock(state_->mutex);
    const bool needs_value = (getter_ != 0U) || (notifier_ != 0U);
    const bool needs_setter = (setter_ != 0U);
    return (!needs_value || state_->has_value || state_->get_handler) && (!needs_setter || state_->set_handler);
  }

 private:
  struct State {
    std::mutex mutex;
    T value{};
    bool has_value{false};
    SetHandler set_handler;
    GetHandler get_handler;
  };
  std::shared_ptr<ServiceBinding> binding_;
  ElementId getter_;
  ElementId setter_;
  ElementId notifier_;
  std::shared_ptr<State> state_;
};

// ------------------------------------------------------------------ proxy side
template <typename T>
class ProxyEvent final {
 public:
  ProxyEvent(std::shared_ptr<ServiceBinding> binding, ElementId id)
      : binding_(std::move(binding)), id_(id), state_(new State()) {}
  ~ProxyEvent() { Unsubscribe(); }
  ProxyEvent(const ProxyEvent&) = delete;
  ProxyEvent& operator=(const ProxyEvent&) = delete;

  core::Result<void> Subscribe(std::size_t max_sample_count) {
    if (!binding_) {
      return core::Result<void>(MakeErrorCode(ComErrc::kServiceNotAvailable));
    }
    std::lock_guard<std::mutex> lock(state_->mutex);
    if (token_ != 0U) {
      return core::Result<void>();
    }
    state_->max_samples = (max_sample_count == 0U) ? 1U : max_sample_count;
    std::shared_ptr<State> state = state_;
    token_ = binding_->Subscribe(id_, [state](const std::shared_ptr<const void>& sample) {
      EventReceiveHandler handler;
      {
        std::lock_guard<std::mutex> l(state->mutex);
        if (state->queue.size() >= state->max_samples) {
          state->queue.pop_front();  // keep the newest samples
          ++state->dropped;
        }
        state->queue.push_back(std::static_pointer_cast<const T>(sample));
        handler = state->handler;
      }
      if (handler) {
        handler();
      }
    });
    return core::Result<void>();
  }

  void Unsubscribe() {
    std::lock_guard<std::mutex> lock(state_->mutex);
    if ((token_ != 0U) && binding_) {
      binding_->Unsubscribe(id_, token_);
    }
    token_ = 0U;
    state_->queue.clear();
  }

  SubscriptionState GetSubscriptionState() const {
    std::lock_guard<std::mutex> lock(state_->mutex);
    return (token_ != 0U) ? SubscriptionState::kSubscribed : SubscriptionState::kNotSubscribed;
  }

  core::Result<void> SetReceiveHandler(EventReceiveHandler handler) {
    std::lock_guard<std::mutex> lock(state_->mutex);
    state_->handler = std::move(handler);
    return core::Result<void>();
  }
  core::Result<void> UnsetReceiveHandler() { return SetReceiveHandler(EventReceiveHandler()); }

  /// Calls f(SamplePtr<T>) for up to max_samples new samples; returns the count.
  template <typename F>
  core::Result<std::size_t> GetNewSamples(F&& f, std::size_t max_samples = 0xFFFFFFFFU) {
    std::deque<SamplePtr<T>> batch;
    {
      std::lock_guard<std::mutex> lock(state_->mutex);
      if (token_ == 0U) {
        return core::Result<std::size_t>::FromError(MakeErrorCode(ComErrc::kNotSubscribed));
      }
      while (!state_->queue.empty() && (batch.size() < max_samples)) {
        batch.push_back(state_->queue.front());
        state_->queue.pop_front();
      }
    }
    for (auto& s : batch) {
      f(std::move(s));
    }
    return core::Result<std::size_t>(batch.size());
  }

  std::size_t GetFreeSampleCount() const {
    std::lock_guard<std::mutex> lock(state_->mutex);
    return state_->max_samples - state_->queue.size();
  }

 private:
  struct State {
    std::mutex mutex;
    std::deque<SamplePtr<T>> queue;
    std::size_t max_samples{1U};
    std::size_t dropped{0U};
    EventReceiveHandler handler;
  };
  std::shared_ptr<ServiceBinding> binding_;
  ElementId id_;
  std::shared_ptr<State> state_;
  std::size_t token_{0U};
};

/// Callable proxy method: Future<Out> operator()(const Args&...).
template <typename Out, typename... Args>
class ProxyMethod final {
 public:
  using Handler = std::function<core::Future<Out>(const Args&...)>;

  ProxyMethod(std::shared_ptr<ServiceBinding> binding, ElementId id) : binding_(std::move(binding)), id_(id) {}

  core::Future<Out> operator()(const Args&... args) {
    std::shared_ptr<void> h = binding_ ? binding_->Handler(id_) : nullptr;
    if (!h) {
      core::Promise<Out> p;
      p.SetError(MakeErrorCode(ComErrc::kServiceNotAvailable));
      return p.get_future();
    }
    return (*std::static_pointer_cast<Handler>(h))(args...);
  }

 private:
  std::shared_ptr<ServiceBinding> binding_;
  ElementId id_;
};

/// Fire-and-forget proxy method.
template <typename... Args>
class ProxyFireAndForgetMethod final {
 public:
  using Handler = std::function<void(const Args&...)>;

  ProxyFireAndForgetMethod(std::shared_ptr<ServiceBinding> binding, ElementId id)
      : binding_(std::move(binding)), id_(id) {}

  void operator()(const Args&... args) {
    std::shared_ptr<void> h = binding_ ? binding_->Handler(id_) : nullptr;
    if (h) {
      (*std::static_pointer_cast<Handler>(h))(args...);
    }
  }

 private:
  std::shared_ptr<ServiceBinding> binding_;
  ElementId id_;
};

template <typename T>
class ProxyField final {
 public:
  ProxyField(std::shared_ptr<ServiceBinding> binding, ElementId getter, ElementId setter, ElementId notifier)
      : getter_(binding, getter), setter_(binding, setter), notifier_(binding, notifier) {}

  core::Future<T> Get() { return getter_(); }
  core::Future<T> Set(const T& value) { return setter_(value); }
  core::Result<void> Subscribe(std::size_t max_sample_count) { return notifier_.Subscribe(max_sample_count); }
  void Unsubscribe() { notifier_.Unsubscribe(); }
  core::Result<void> SetReceiveHandler(EventReceiveHandler h) { return notifier_.SetReceiveHandler(std::move(h)); }
  template <typename F>
  core::Result<std::size_t> GetNewSamples(F&& f, std::size_t max_samples = 0xFFFFFFFFU) {
    return notifier_.GetNewSamples(std::forward<F>(f), max_samples);
  }

 private:
  ProxyMethod<T> getter_;
  ProxyMethod<T, T> setter_;
  ProxyEvent<T> notifier_;
};

}  // namespace runtime
}  // namespace com
}  // namespace ara

#endif  // ARA_COM_COM_H_
